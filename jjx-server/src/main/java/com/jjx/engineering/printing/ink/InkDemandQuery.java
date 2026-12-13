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
    public Map<String,Object> detail(long id) {
        var rows=jdbc.queryForList("SELECT "+HEAD+" FROM ink_demand WHERE demand_id=?",id);require(!rows.isEmpty(),"需求单不存在");enrich(rows);return rows.getFirst();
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
    private Map<String,BigDecimal> balances() {
        Map<String,BigDecimal> result=new HashMap<>();
        for(var row:ledger.summary(null))result.put(ColorCode.normalize(row.get("colorNo").toString()),decimal(row,"balanceGrams").max(BigDecimal.ZERO));return result;
    }
    private void enrich(List<Map<String,Object>> heads) {
        if(heads.isEmpty())return;
        var ids=heads.stream().map(r->r.get("demandId")).toList();
        var lines=jdbc.queryForList("SELECT line_id AS lineId,demand_id AS demandId,color_no AS colorNo,demand_grams AS demandGrams FROM ink_demand_line WHERE demand_id IN ("+marks(ids.size())+") ORDER BY line_id",ids.toArray());
        var lineIds=lines.stream().map(r->r.get("lineId")).toList();
        List<Map<String,Object>> allocations=lineIds.isEmpty()?List.of():jdbc.queryForList("SELECT allocation_id AS allocationId,line_id AS lineId,batch_id AS batchId,ledger_id AS ledgerId,grams,status FROM ink_demand_allocation WHERE line_id IN ("+marks(lineIds.size())+") ORDER BY allocation_id",lineIds.toArray());
        var ledgerIds=allocations.stream().filter(r->r.get("ledgerId")!=null).map(r->r.get("ledgerId")).distinct().toList();
        Set<Long> valid=new HashSet<>(),reversed=new HashSet<>();
        if(!ledgerIds.isEmpty()) {
            var args=new ArrayList<Object>(ledgerIds);args.addAll(ledgerIds);
            for(var row:jdbc.queryForList("SELECT ledger_id,reverse_of FROM ink_ledger WHERE ledger_id IN ("+marks(ledgerIds.size())+") OR reverse_of IN ("+marks(ledgerIds.size())+")",args.toArray())) {
                valid.add(number(row,"ledger_id"));if(row.get("reverse_of")!=null)reversed.add(number(row,"reverse_of"));
            }
        }
        valid.removeAll(reversed);var holds=reservations();var balances=balances();
        for(var line:lines) {
            long id=number(line,"lineId");String color=line.get("colorNo").toString();
            var assigned=allocations.stream().filter(r->number(r,"lineId")==id).toList();
            BigDecimal done=assigned.stream().filter(r->r.get("ledgerId")!=null&&valid.contains(number(r,"ledgerId"))).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal mine=holds.stream().filter(r->number(r,"lineId")==id).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal others=holds.stream().filter(r->r.get("colorNo").equals(color)&&number(r,"lineId")!=id).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal available=balances.getOrDefault(color,BigDecimal.ZERO).subtract(others).max(BigDecimal.ZERO),remaining=decimal(line,"demandGrams").subtract(done).max(BigDecimal.ZERO);
            line.put("postedGrams",done);line.put("remainingGrams",remaining);line.put("reservedGrams",mine);line.put("availableGrams",available);line.put("gapGrams",remaining.subtract(available).max(BigDecimal.ZERO));line.put("allocations",assigned);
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
                if(replenish){line.remove("availableGrams");line.remove("gapGrams");line.remove("reservedGrams");}
            }
        }
    }
    @SuppressWarnings("unchecked") public static List<Map<String,Object>> lines(Map<String,Object> head){return (List<Map<String,Object>>)head.get("lines");}
    private static String marks(int count){return String.join(",",Collections.nCopies(count,"?"));}
}
