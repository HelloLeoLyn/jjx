package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.util.*;
import static com.jjx.engineering.printing.ink.InkDemandRepository.*;
import static com.jjx.engineering.printing.ink.InkDemandCommands.*;

/** 读模型：需求各表单表批量IN组装；预占展示仅3表按FK JOIN。余额只读007。 */
@Repository @RequiredArgsConstructor
public class InkDemandQuery {
    private final JdbcTemplate jdbc;
    private final InkLedgerQuery ledger;
    private final InkKitService kit;
    private static final String HEAD="demand_id AS demandId,demand_no AS demandNo,source_type AS sourceType,source_id AS sourceId,source_no AS sourceNo,nature,status,remark,close_reason AS closeReason,create_by AS createBy,create_time AS createTime";
    public Map<String,Object> page(String keyword,int page,int size) {
        String term="%"+Objects.toString(keyword,"").trim()+"%";
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand WHERE demand_no LIKE ? OR source_no LIKE ?",Long.class,term,term);
        var rows=jdbc.queryForList("SELECT "+HEAD+" FROM ink_demand WHERE demand_no LIKE ? OR source_no LIKE ? ORDER BY demand_id DESC LIMIT ? OFFSET ?",term,term,size,(page-1)*size);
        enrich(rows);return Map.of("records",rows,"total",total);
    }
    /** Existing active consumption demands for one real work order; source index bounds the read. */
    public List<Map<String,Object>> orderDemands(long orderId) {
        var rows=jdbc.queryForList("SELECT "+HEAD+" FROM ink_demand WHERE source_type=? AND source_id=? AND nature=? AND status<>? ORDER BY demand_id",
                Source.PRODUCTION_ORDER.name(),orderId,Nature.CONSUME.name(),Status.CLOSED.name());
        enrich(rows);return rows;
    }

    /**
     * 011 开工门禁读模型：当前生产工单未关闭的消耗需求行及有效覆盖量。
     * 读模型 2 表 JOIN（ink_demand_line.demand_id 走 uk_ink_demand_color 前导列；ink_demand 按 idx_ink_demand_source 过滤）；分配、预占、流水均按行ID/批次ID单表批量IN组装。
     * 有效量只认：PLANNED 且批次存在且未撤销/报废、POSTED 且流水未红冲、ACTIVE 且未释放（扣已用）。
     */
    public List<Map<String,Object>> productionOrderCoverage(long orderId) {
        var lines=jdbc.queryForList("""
                SELECT l.line_id AS lineId,l.demand_id AS demandId,h.demand_no AS demandNo,
                       h.status AS demandStatus,l.color_no AS colorNo,l.demand_grams AS demandGrams
                  FROM ink_demand_line l JOIN ink_demand h ON h.demand_id=l.demand_id
                 WHERE h.source_type=? AND h.source_id=? AND h.nature=? AND h.status<>?
                 ORDER BY l.line_id
                """,Source.PRODUCTION_ORDER.name(),orderId,Nature.CONSUME.name(),Status.CLOSED.name());
        if(lines.isEmpty()) return lines;
        var lineIds=lines.stream().map(r->number(r,"lineId")).toList();
        var coverage=coverageByLine(lineIds);
        for(var line:lines) {
            var item=coverage.getOrDefault(number(line,"lineId"),LineCoverage.EMPTY);
            line.put("plannedGrams",item.planned());
            line.put("postedGrams",item.posted());
            line.put("reservedGrams",item.reserved());
        }
        return lines;
    }

    /** 有效 ACTIVE 预占：未释放且对应批次存在且未撤销/报废，覆盖量为 grams-used_grams。 */
    private Map<Long,BigDecimal> activeReservedByLine(List<Long> lineIds) {
        Map<Long,BigDecimal> result=new HashMap<>();
        if(lineIds==null||lineIds.isEmpty())return result;
        var args=new ArrayList<Object>();args.add(ReservationStatus.ACTIVE.name());args.addAll(lineIds);
        var reservations=jdbc.queryForList("SELECT line_id AS lineId,batch_id AS batchId,grams,used_grams AS usedGrams FROM ink_demand_reservation WHERE status=? AND line_id IN ("+marks(lineIds.size())+")",args.toArray());
        if(reservations.isEmpty())return result;
        var batchIds=reservations.stream().map(r->number(r,"batchId")).distinct().toList();
        Set<Long> valid=new HashSet<>();
        for(var row:jdbc.queryForList("SELECT batch_id AS batchId,status FROM ink_batch WHERE batch_id IN ("+marks(batchIds.size())+")",batchIds.toArray())) {
            String status=Objects.toString(row.get("status"),"");
            if(!InkBatchStatus.VOID.name().equals(status)&&!InkBatchStatus.CANCELLED.name().equals(status))valid.add(number(row,"batchId"));
        }
        for(var row:reservations) {
            if(!valid.contains(number(row,"batchId")))continue;
            BigDecimal left=decimal(row,"grams").subtract(decimal(row,"usedGrams")).max(BigDecimal.ZERO);
            if(left.signum()>0)result.merge(number(row,"lineId"),left,BigDecimal::add);
        }
        return result;
    }

    /** 单行有效覆盖来源；需求页面与开工门禁共用同一组口径，避免两端各算一遍。 */
    private record LineCoverage(BigDecimal planned,BigDecimal posted,BigDecimal reserved) {
        private static final LineCoverage EMPTY=new LineCoverage(BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO);
        private BigDecimal covered(){return planned.add(posted).add(reserved);}
    }

    /**
     * 当前行集合的有效覆盖：PLANNED 调配（批次有效）、POSTED 领用（流水未红冲）、ACTIVE 预占（未释放且批次有效，扣已用）。
     * 读模型只按行ID/批次ID单表批量IN组装，不跨聚合JOIN，也不重复计算释放/红冲/无效记录。
     */
    private Map<Long,LineCoverage> coverageByLine(List<Long> lineIds) {
        if(lineIds==null||lineIds.isEmpty()) return Map.of();
        var planned=plannedByLine(lineIds);
        var posted=postedByLine(lineIds);
        var reserved=activeReservedByLine(lineIds);
        Map<Long,LineCoverage> result=new HashMap<>();
        for(var id:new HashSet<>(lineIds)) {
            result.put(id,new LineCoverage(planned.getOrDefault(id,BigDecimal.ZERO),posted.getOrDefault(id,BigDecimal.ZERO),reserved.getOrDefault(id,BigDecimal.ZERO)));
        }
        return result;
    }

    private static CoverageStatus coverageStatus(BigDecimal demand,LineCoverage coverage) {
        if(coverage.covered().signum()<=0) return CoverageStatus.NONE;
        if(coverage.covered().compareTo(demand)>=0) return CoverageStatus.COVERED;
        int sources=(coverage.planned().signum()>0?1:0)+(coverage.posted().signum()>0?1:0)+(coverage.reserved().signum()>0?1:0);
        if(sources>1) return CoverageStatus.PARTIAL;
        if(coverage.posted().signum()>0) return CoverageStatus.POSTED;
        if(coverage.planned().signum()>0) return CoverageStatus.PLANNED;
        return CoverageStatus.RESERVED;
    }

    /** Free grams per colour = AVAILABLE batch ledger balance minus effective reservations, floored per batch. */
    public List<Map<String,Object>> availability(java.util.Collection<String> colors) {
        if (colors==null || colors.isEmpty()) return List.of();
        var wanted=colors.stream().map(ColorCode::normalize).distinct().sorted().toList();
        var batches=ledger.batchesByColors(wanted);
        var ids=batches.stream().map(row->number(row,"batchId")).toList();
        Map<Long,BigDecimal> held=new HashMap<>();
        if (!ids.isEmpty()) {
            var args=new ArrayList<Object>();args.add(ReservationStatus.ACTIVE.name());args.addAll(ids);
            // Single-table IN by indexed batch_id; no cross-aggregate join, no second balance calculation.
            for (var row:jdbc.queryForList("SELECT batch_id AS batchId,SUM(grams-used_grams) AS heldGrams FROM ink_demand_reservation WHERE status=? AND batch_id IN ("+marks(ids.size())+") GROUP BY batch_id",args.toArray()))
                held.put(number(row,"batchId"),decimal(row,"heldGrams"));
        }
        var result=new ArrayList<Map<String,Object>>();
        for (var color:wanted) {
            BigDecimal balance=BigDecimal.ZERO,reserved=BigDecimal.ZERO,free=BigDecimal.ZERO;int count=0;
            for (var batch:batches) {
                if (!color.equals(ColorCode.normalize(Objects.toString(batch.get("colorNo"),""))) || !InkBatchStatus.AVAILABLE.name().equals(batch.get("status"))) continue;
                BigDecimal grams=decimal(batch,"balanceGrams").max(BigDecimal.ZERO),hold=held.getOrDefault(number(batch,"batchId"),BigDecimal.ZERO).max(BigDecimal.ZERO);
                BigDecimal available=grams.subtract(hold).max(BigDecimal.ZERO);
                balance=balance.add(grams);reserved=reserved.add(hold);free=free.add(available);if(available.signum()>0)count++;
            }
            result.add(Map.of("colorNo",color,"balanceGrams",balance,"reservedGrams",reserved,"availableGrams",free,"availableBatchCount",count));
        }
        return result;
    }

    public Map<String,Object> detail(long id) {
        var rows=jdbc.queryForList("SELECT "+HEAD+" FROM ink_demand WHERE demand_id=?",id);require(!rows.isEmpty(),"需求单不存在");enrich(rows);return rows.getFirst();
    }
    /** 打样当前轮次的油墨需求（可按工序过滤）；只读展示，写操作仍走需求行/预占/领用接口。 */
    public List<Map<String,Object>> sampleDemands(long sampleOrderId,int roundNo,Long processId) {
        var args=new ArrayList<Object>(List.of(Source.ENGINEERING_SAMPLE.name(),sampleOrderId,roundNo));
        String sql="SELECT "+HEAD+",source_round_no AS sourceRoundNo,source_process_id AS sourceProcessId FROM ink_demand WHERE source_type=? AND source_id=? AND source_round_no=?";
        if(processId!=null){sql+=" AND source_process_id=?";args.add(processId);}
        sql+=" ORDER BY demand_id DESC";
        var rows=jdbc.queryForList(sql,args.toArray());if(rows.isEmpty())return rows;
        enrich(rows);return rows;
    }
    /** 打样领用前读取需求行上下文；2表JOIN（line.demand_id有索引），由服务层再按样品单/轮次/工序校验。 */
    public Map<String,Object> sampleLineContext(long lineId) {
        var rows=jdbc.queryForList("""
                SELECT l.line_id AS lineId,l.demand_id AS demandId,l.color_no AS colorNo,l.demand_grams AS demandGrams,
                       h.source_type AS sourceType,h.source_id AS sourceId,h.source_round_no AS sourceRoundNo,
                       h.source_process_id AS sourceProcessId,h.nature AS nature,h.status AS status
                  FROM ink_demand_line l JOIN ink_demand h ON h.demand_id=l.demand_id
                 WHERE l.line_id=?
                """,lineId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 需求单号取号下限：同前缀存量最大流水+1，清库/回滚后不从 1 撞存量（仿 InkBatchQuery.nextBatchSequenceFloor）。 */
    public long nextDemandSequenceFloor(String prefix) {
        Long max=jdbc.queryForObject("SELECT MAX(CAST(SUBSTRING_INDEX(demand_no,'-',-1) AS UNSIGNED)) FROM ink_demand WHERE demand_no LIKE ?",Long.class,prefix+"%");
        return max==null?0L:max+1;
    }
    public Set<String> orderColors(long id) {
        var result=kit.checkOrder(id);require(result.verified(),Objects.toString(result.message(),"工单冻结规范未核验"));
        Set<String> colors=new TreeSet<>();for(var row:result.checks())colors.add(ColorCode.normalize(Objects.toString(row.get("resourceCode"),"")));
        require(!colors.isEmpty()&&!colors.contains(""),"冻结规范没有可用色号");return colors;
    }
    public List<Map<String,Object>> reservations() {
        // 三表FK索引：reservation.line_id -> line.PK -> demand.PK，过滤ACTIVE。
        return jdbc.queryForList("SELECT r.reservation_id AS reservationId,r.line_id AS lineId,r.batch_id AS batchId,r.grams-r.used_grams AS grams,l.color_no AS colorNo,h.demand_id AS demandId,h.demand_no AS demandNo,r.create_by AS createBy,r.create_time AS createTime FROM ink_demand_reservation r JOIN ink_demand_line l ON l.line_id=r.line_id JOIN ink_demand h ON h.demand_id=l.demand_id WHERE r.status=? ORDER BY r.reservation_id",ReservationStatus.ACTIVE.name());
    }
    public List<Map<String,Object>> batches(long lineId) {
        var color=jdbc.queryForObject("SELECT color_no FROM ink_demand_line WHERE line_id=?",String.class,lineId);
        var holds=reservations();var rows=ledger.batches(color);
        for(var row:rows) {
            long batch=number(row,"batchId");var matching=holds.stream().filter(r->number(r,"batchId")==batch).toList();
            BigDecimal reserved=matching.stream().map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            row.put("reservedGrams",reserved);row.put("freeGrams",decimal(row,"balanceGrams").subtract(reserved).max(BigDecimal.ZERO));row.put("reservations",matching);
        }
        return rows;
    }
    public List<Map<String,Object>> gaps() {
        var heads=jdbc.queryForList("SELECT "+HEAD+" FROM ink_demand WHERE nature=? AND status<>?",Nature.CONSUME.name(),Status.CLOSED.name());
        enrich(heads);Map<String,BigDecimal> needs=new TreeMap<>();
        for(var head:heads)for(var row:lines(head))needs.merge(row.get("colorNo").toString(),decimal(row,"remainingGrams"),BigDecimal::add);
        Map<String,BigDecimal> balances=balances();List<Map<String,Object>> result=new ArrayList<>();
        needs.forEach((color,need)->{if(need.signum()>0){BigDecimal available=balances.getOrDefault(color,BigDecimal.ZERO);result.add(Map.of("colorNo",color,"needGrams",need,"availableGrams",available,"gapGrams",need.subtract(available).max(BigDecimal.ZERO)));}});
        return result;
    }

    /**
     * 009 合并调墨拣选：未关闭的消耗需求行。读模型2表JOIN（line.demand_id 有FK索引，
     * 需求按 nature/status 走 idx_ink_demand_state），剩余量再由分配+流水单表批量IN组装。
     */
    public List<Map<String,Object>> openLines(String colorNo) {
        var args=new ArrayList<Object>(List.of(Nature.CONSUME.name(),Status.OPEN.name(),Status.PARTIAL.name()));
        String where=" WHERE h.nature=? AND h.status IN (?,?)";
        if(colorNo!=null&&!colorNo.isBlank()){where+=" AND l.color_no=?";args.add(ColorCode.normalize(colorNo));}
        var rows=jdbc.queryForList("SELECT l.line_id AS lineId,l.demand_id AS demandId,h.demand_no AS demandNo,h.source_type AS sourceType,h.source_no AS sourceNo,h.status AS status,l.color_no AS colorNo,l.demand_grams AS demandGrams FROM ink_demand_line l JOIN ink_demand h ON h.demand_id=l.demand_id"+where+" ORDER BY h.demand_id,l.line_id",args.toArray());
        if(rows.isEmpty())return rows;
        var lineIds=rows.stream().map(r->number(r,"lineId")).toList();
        var posted=postedByLine(lineIds);
        var planned=plannedByLine(lineIds);
        var open=new ArrayList<Map<String,Object>>();
        for(var row:rows) {
            long lineId=number(row,"lineId");
            BigDecimal done=posted.getOrDefault(lineId,BigDecimal.ZERO);
            BigDecimal held=planned.getOrDefault(lineId,BigDecimal.ZERO);
            BigDecimal remaining=decimal(row,"demandGrams").subtract(done).max(BigDecimal.ZERO);
            if(remaining.signum()<=0)continue;
            BigDecimal mixable=remaining.subtract(held).max(BigDecimal.ZERO);
            row.put("postedGrams",done);row.put("plannedGrams",held);row.put("remainingGrams",remaining);row.put("mixableGrams",mixable);open.add(row);
        }
        return open;
    }

    /** 009：需求行有效已领用量（已过账且未被红冲），写路径回填与页面剩余量共用。 */
    public BigDecimal posted(long lineId) {
        return postedByLine(List.of(lineId)).getOrDefault(lineId,BigDecimal.ZERO);
    }

    /** 已调配待领用量：PLANNED 且对应 ink_batch 非 VOID/CANCELLED 的分配克数合计；合并预检与页面共用。 */
    public BigDecimal planned(long lineId) {
        return plannedByLine(List.of(lineId)).getOrDefault(lineId,BigDecimal.ZERO);
    }

    /** 读模型：分配表按行ID批量IN，批次状态单表批量IN；不跨聚合JOIN。 */
    private Map<Long,BigDecimal> plannedByLine(List<Long> lineIds) {
        Map<Long,BigDecimal> result=new HashMap<>();
        if(lineIds==null||lineIds.isEmpty())return result;
        var args=new ArrayList<Object>();args.add(AllocationStatus.PLANNED.name());args.addAll(lineIds);
        var allocations=jdbc.queryForList("SELECT line_id AS lineId,batch_id AS batchId,grams FROM ink_demand_allocation WHERE status=? AND line_id IN ("+marks(lineIds.size())+")",args.toArray());
        if(allocations.isEmpty())return result;
        var batchIds=allocations.stream().map(r->number(r,"batchId")).distinct().toList();
        Set<Long> valid=new HashSet<>();
        for(var row:jdbc.queryForList("SELECT batch_id AS batchId,status FROM ink_batch WHERE batch_id IN ("+marks(batchIds.size())+")",batchIds.toArray())) {
            String status=Objects.toString(row.get("status"),"");
            if(!InkBatchStatus.VOID.name().equals(status)&&!InkBatchStatus.CANCELLED.name().equals(status))valid.add(number(row,"batchId"));
        }
        for(var row:allocations) {
            if(!valid.contains(number(row,"batchId")))continue;
            result.merge(number(row,"lineId"),decimal(row,"grams"),BigDecimal::add);
        }
        return result;
    }

    /** 读模型：分配表按行ID批量IN，流水ID批量IN查红冲关系；不跨聚合JOIN。 */
    private Map<Long,BigDecimal> postedByLine(List<Long> lineIds) {
        Map<Long,BigDecimal> result=new HashMap<>();
        if(lineIds==null||lineIds.isEmpty())return result;
        var allocationArgs=new ArrayList<Object>();allocationArgs.add(AllocationStatus.POSTED.name());allocationArgs.addAll(lineIds);
        var allocations=jdbc.queryForList("SELECT allocation_id AS allocationId,line_id AS lineId,ledger_id AS ledgerId,grams FROM ink_demand_allocation WHERE status=? AND line_id IN ("+marks(lineIds.size())+ ") ORDER BY allocation_id",allocationArgs.toArray());
        if(allocations.isEmpty())return result;
        var ledgerIds=allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->number(r,"ledgerId")).distinct().toList();
        Set<Long> valid=new HashSet<>(),reversed=new HashSet<>();
        if(!ledgerIds.isEmpty()) {
            var ledgerArgs=new ArrayList<Object>(ledgerIds);ledgerArgs.addAll(ledgerIds);
            for(var row:jdbc.queryForList("SELECT ledger_id,reverse_of FROM ink_ledger WHERE ledger_id IN ("+marks(ledgerIds.size())+") OR reverse_of IN ("+marks(ledgerIds.size())+")",ledgerArgs.toArray())) {
                valid.add(number(row,"ledger_id"));if(row.get("reverse_of")!=null)reversed.add(number(row,"reverse_of"));
            }
            valid.removeAll(reversed);
        }
        var sampleLines=sampleLineIds(allocations.stream().filter(r->r.get("ledgerId")!=null&&valid.contains(number(r,"ledgerId"))).map(r->number(r,"lineId")).distinct().toList());
        Map<Long,BigDecimal> returnLeft=sampleLines.isEmpty()?new HashMap<>():new HashMap<>(returnsByLedger(allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->number(r,"ledgerId")).distinct().toList()));
        for(var row:allocations) {
            if(row.get("ledgerId")==null||!valid.contains(number(row,"ledgerId")))continue;
            long lineId=number(row,"lineId");BigDecimal grams=decimal(row,"grams");
            if(sampleLines.contains(lineId)) {
                long ledgerId=number(row,"ledgerId");BigDecimal left=returnLeft.getOrDefault(ledgerId,BigDecimal.ZERO);
                BigDecimal used=grams.min(left);grams=grams.subtract(used);returnLeft.put(ledgerId,left.subtract(used));
            }
            if(grams.signum()>0)result.merge(lineId,grams,BigDecimal::add);
        }
        return result;
    }
    /** 打样需求净满足量要扣退回：按原流水顺序冲减，生产/手工流水无退回不进入该分支。 */
    private Set<Long> sampleLineIds(List<Long> lineIds) {
        if(lineIds==null||lineIds.isEmpty())return Set.of();
        var args=new ArrayList<Object>();args.add(Source.ENGINEERING_SAMPLE.name());args.addAll(lineIds);
        return new HashSet<>(jdbc.queryForList("SELECT l.line_id FROM ink_demand_line l JOIN ink_demand h ON h.demand_id=l.demand_id WHERE h.source_type=? AND l.line_id IN ("+marks(lineIds.size())+")",Long.class,args.toArray()));
    }
    private Map<Long,BigDecimal> returnsByLedger(List<Long> ledgerIds) {
        Map<Long,BigDecimal> result=new HashMap<>();if(ledgerIds==null||ledgerIds.isEmpty())return result;
        var args=new ArrayList<Object>(ledgerIds);
        for(var row:jdbc.queryForList("SELECT return_of AS ledgerId,COALESCE(SUM(grams),0) AS grams FROM ink_ledger WHERE transaction_type='RETURN' AND return_of IN ("+marks(ledgerIds.size())+") GROUP BY return_of",args.toArray()))result.put(number(row,"ledgerId"),decimal(row,"grams"));
        return result;
    }

    private Map<String,BigDecimal> balances() {
        Map<String,BigDecimal> result=new HashMap<>();
        for(var row:ledger.summary(null))result.put(ColorCode.normalize(row.get("colorNo").toString()),decimal(row,"balanceGrams").max(BigDecimal.ZERO));return result;
    }
    private void enrich(List<Map<String,Object>> heads) {
        if(heads.isEmpty())return;
        var ids=heads.stream().map(r->r.get("demandId")).toList();
        var lines=jdbc.queryForList("SELECT line_id AS lineId,demand_id AS demandId,color_no AS colorNo,demand_grams AS demandGrams FROM ink_demand_line WHERE demand_id IN ("+marks(ids.size())+") ORDER BY line_id",ids.toArray());
        var lineIds=lines.stream().map(r->number(r,"lineId")).toList();
        var coverage=coverageByLine(lineIds);
        List<Map<String,Object>> allocations=lineIds.isEmpty()?List.of():jdbc.queryForList("SELECT allocation_id AS allocationId,line_id AS lineId,batch_id AS batchId,ledger_id AS ledgerId,grams,status,posted_time AS postedTime FROM ink_demand_allocation WHERE line_id IN ("+marks(lineIds.size())+") ORDER BY allocation_id",lineIds.toArray());
        var ledgerIds=allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->r.get("ledgerId")).distinct().toList();
        Set<Long> valid=new HashSet<>(),reversed=new HashSet<>();
        if(!ledgerIds.isEmpty()) {
            var args=new ArrayList<Object>(ledgerIds);args.addAll(ledgerIds);
            for(var row:jdbc.queryForList("SELECT ledger_id,reverse_of FROM ink_ledger WHERE ledger_id IN ("+marks(ledgerIds.size())+") OR reverse_of IN ("+marks(ledgerIds.size())+")",args.toArray())) {
                valid.add(number(row,"ledger_id"));if(row.get("reverse_of")!=null)reversed.add(number(row,"reverse_of"));
            }
        }
        valid.removeAll(reversed);
        var sampleLines=sampleLineIds(allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->number(r,"lineId")).distinct().toList());
        Map<Long,BigDecimal> returnLeft=sampleLines.isEmpty()?new HashMap<>():new HashMap<>(returnsByLedger(allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->number(r,"ledgerId")).distinct().toList()));
        Map<Long,BigDecimal> netAllocations=new HashMap<>();
        for(var allocation:allocations) {
            if(allocation.get("ledgerId")==null||!valid.contains(number(allocation,"ledgerId")))continue;
            long lineId=number(allocation,"lineId");BigDecimal grams=decimal(allocation,"grams");
            if(sampleLines.contains(lineId)) {
                long ledgerId=number(allocation,"ledgerId");BigDecimal left=returnLeft.getOrDefault(ledgerId,BigDecimal.ZERO);
                BigDecimal used=grams.min(left);grams=grams.subtract(used);returnLeft.put(ledgerId,left.subtract(used));
            }
            netAllocations.put(number(allocation,"allocationId"),grams);
        }
        // 009：分配明细带出批次/罐号（单表批量IN），页面展示履行来源；不跨聚合JOIN。
        var batchIds=allocations.stream().map(r->number(r,"batchId")).distinct().toList();
        Map<Long,Map<String,Object>> batchInfo=new HashMap<>();
        if(!batchIds.isEmpty())for(var row:jdbc.queryForList("SELECT batch_id AS batchId,batch_no AS batchNo,tank_no AS tankNo FROM ink_batch WHERE batch_id IN ("+marks(batchIds.size())+")",batchIds.toArray()))batchInfo.put(number(row,"batchId"),row);
        for(var allocation:allocations) {
            var info=batchInfo.get(number(allocation,"batchId"));
            if(info!=null){allocation.put("batchNo",info.get("batchNo"));allocation.put("tankNo",info.get("tankNo"));}
            allocation.put("valid",allocation.get("ledgerId")!=null&&valid.contains(number(allocation,"ledgerId")));
            allocation.put("reversed",allocation.get("ledgerId")!=null&&reversed.contains(number(allocation,"ledgerId")));
        }
        var holds=reservations();var balances=balances();
        for(var line:lines) {
            long id=number(line,"lineId");String color=line.get("colorNo").toString();
            var assigned=allocations.stream().filter(r->number(r,"lineId")==id).toList();
            BigDecimal done=assigned.stream().filter(r->Boolean.TRUE.equals(r.get("valid"))).map(r->netAllocations.getOrDefault(number(r,"allocationId"),decimal(r,"grams"))).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal mine=holds.stream().filter(r->number(r,"lineId")==id).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal others=holds.stream().filter(r->r.get("colorNo").equals(color)&&number(r,"lineId")!=id).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal available=balances.getOrDefault(color,BigDecimal.ZERO).subtract(others).max(BigDecimal.ZERO),remaining=decimal(line,"demandGrams").subtract(done).max(BigDecimal.ZERO);
            line.put("postedGrams",done);line.put("remainingGrams",remaining);line.put("reservedGrams",mine);line.put("availableGrams",available);line.put("gapGrams",remaining.subtract(available).max(BigDecimal.ZERO));line.put("allocations",assigned);
            var effective=coverage.getOrDefault(id,LineCoverage.EMPTY);
            BigDecimal demand=decimal(line,"demandGrams"),covered=effective.covered();
            line.put("effectivePlannedGrams",effective.planned());line.put("effectivePostedGrams",effective.posted());line.put("effectiveReservedGrams",effective.reserved());
            line.put("effectiveCoveredGrams",covered);line.put("uncoveredGrams",demand.subtract(covered).max(BigDecimal.ZERO));
            line.put("coverageStatus",coverageStatus(demand,effective).name());
        }
        for(var head:heads) {
            var own=lines.stream().filter(r->number(r,"demandId")==number(head,"demandId")).toList();head.put("lines",own);
            boolean replenish=Nature.REPLENISH.name().equals(head.get("nature"));
            if(!Status.CLOSED.name().equals(head.get("status"))) {
                boolean complete=!own.isEmpty()&&own.stream().allMatch(r->decimal(r,"remainingGrams").signum()==0),partial=own.stream().anyMatch(r->decimal(r,"postedGrams").signum()>0);
                head.put("status",(complete?(replenish?Status.COMPLETED:Status.FULFILLED):(!replenish&&partial?Status.PARTIAL:Status.OPEN)).name());
            }
            for(var line:own) {
                line.put(replenish?"receivedGrams":"fulfilledGrams",line.remove("postedGrams"));
                if(replenish){
                    line.remove("availableGrams");line.remove("gapGrams");line.remove("reservedGrams");
                    line.remove("effectivePlannedGrams");line.remove("effectivePostedGrams");line.remove("effectiveReservedGrams");
                    line.remove("effectiveCoveredGrams");line.remove("uncoveredGrams");line.remove("coverageStatus");
                }
            }
        }
    }
    @SuppressWarnings("unchecked") public static List<Map<String,Object>> lines(Map<String,Object> head){return (List<Map<String,Object>>)head.get("lines");}
    private static String marks(int count){return String.join(",",Collections.nCopies(count,"?"));}
}
