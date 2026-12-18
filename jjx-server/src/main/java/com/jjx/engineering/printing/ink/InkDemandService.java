package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import static com.jjx.engineering.printing.ink.InkDemandRepository.*;
import static com.jjx.engineering.printing.ink.InkDemandCommands.*;

@Service @RequiredArgsConstructor
@Transactional(rollbackFor=Exception.class,isolation=Isolation.READ_COMMITTED)
public class InkDemandService {
    private final InkDemandRepository repository;
    private final InkDemandQuery query;
    private final InkLedgerQuery balances;
    private final InkLedgerRepository ledger;
    /** 009：合并调墨复用调配单创建入口，调配单仍是唯一入库凭据。 */
    private final InkBatchService batchService;
    /** 需求单号业务序列（INK-DEMAND-yyMM-####）。 */
    private final RedisSequenceService sequences;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private InkSampleSourcePolicy sampleSourcePolicy;
    @org.springframework.beans.factory.annotation.Autowired
    public void setSampleSourcePolicy(InkSampleSourcePolicy sampleSourcePolicy){this.sampleSourcePolicy=sampleSourcePolicy;}
    private InkSampleSourcePolicy sampleSource(){if(sampleSourcePolicy==null)throw new com.jjx.common.exception.BusinessException("打样来源校验未配置");return sampleSourcePolicy;}
    /** Plan-conversion entry: lock the real work order, reuse its unclosed consumption demand, or create once. */
    public Map<String,Object> createForOrder(long orderId,Create raw) {
        require(raw!=null && raw.sourceType()==Source.PRODUCTION_ORDER && Objects.equals(raw.sourceId(),orderId)
                && raw.nature()==Nature.CONSUME,"只能为该生产工单创建消耗需求");
        var order=repository.order(orderId);
        require("WORK_ORDER".equals(order.get("order_type")),"请选择生产工单，不能选择计划");
        require(!cancelled(order),"工单已取消");
        var existing=query.orderDemands(orderId);
        if (!existing.isEmpty()) return Map.of("reused",true,"demand",existing.getFirst());
        return Map.of("reused",false,"demand",create(raw));
    }

    public Map<String,Object> create(Create raw) {
        require(raw!=null&&raw.sourceType()!=null&&raw.nature()!=null,"请选择来源和需求性质");
        require(raw.lines()!=null&&!raw.lines().isEmpty()&&raw.lines().size()<=100,"需求须有1至100行");
        String key=text(raw.requestId(),64,"请求标识"),remark=Objects.toString(raw.remark(),"").trim();require(remark.length()<=500,"备注最多500字");
        Map<String,BigDecimal> colors=new TreeMap<>();
        for(var line:raw.lines()){require(line!=null,"需求行不能为空");String color=ColorCode.normalize(line.colorNo());positive(line.grams());require(!colors.containsKey(color),"色号不能重复");colors.put(color,line.grams().setScale(3));}
        String sourceNo=Objects.toString(raw.sourceNo(),"").trim();Long specId=null;
        Integer sourceRoundNo=raw.sourceRoundNo();Long sourceProcessId=raw.sourceProcessId();
        if(raw.sourceType()==Source.PRODUCTION_ORDER) {
            require(sourceRoundNo==null&&sourceProcessId==null,"生产工单来源不支持打样轮次/工序");
            require(raw.sourceId()!=null&&raw.sourceId()>0,"请选择生产工单");var order=repository.order(raw.sourceId());
            require("WORK_ORDER".equals(order.get("order_type")),"请选择生产工单，不能选择计划");require(!cancelled(order),"工单已取消");
            require(query.orderColors(raw.sourceId()).equals(colors.keySet()),"工单色号必须完整取自该工单冻结规范，不能手填或遗漏");
            sourceNo=Objects.toString(order.get("order_no"),"");specId=order.get("work_spec_version_id")==null?null:number(order,"work_spec_version_id");
        } else if(raw.sourceType()==Source.ENGINEERING_SAMPLE) {
            boolean linked=raw.sourceId()!=null||sourceRoundNo!=null||sourceProcessId!=null;
            if(linked) {
                require(raw.sourceId()!=null&&raw.sourceId()>0&&sourceRoundNo!=null&&sourceRoundNo>0&&sourceProcessId!=null&&sourceProcessId>0,"打样需求须提供样品单、轮次和印刷工序");
                require(raw.nature()==Nature.CONSUME,"打样需求只支持消耗需求");
                var context=sampleSource().requireOperable(raw.sourceId(),sourceRoundNo,sourceProcessId);
                require(context.colors().containsAll(colors.keySet()),"需求色号必须取自该打样印刷工序");
                sourceNo=context.sampleOrderNo();
            } else sourceNo=text(sourceNo,100,"打样来源单号");
        } else {
            require(sourceRoundNo==null&&sourceProcessId==null,"仅打样来源支持轮次和印刷工序");
        }
        require(sourceNo.length()<=100,"来源单号最多100字");require(raw.sourceId()==null||raw.sourceId()>0,"来源ID无效");
        Map<String,Object> hashInput=new LinkedHashMap<>();
        hashInput.put("sourceType",raw.sourceType());hashInput.put("sourceId",raw.sourceId());hashInput.put("sourceNo",sourceNo);
        hashInput.put("nature",raw.nature());hashInput.put("requestId",key);hashInput.put("remark",remark);
        hashInput.put("lines",colors.entrySet().stream().map(e->new Line(e.getKey(),e.getValue())).toList());
        if(sourceRoundNo!=null)hashInput.put("sourceRoundNo",sourceRoundNo);
        if(sourceProcessId!=null)hashInput.put("sourceProcessId",sourceProcessId);
        String hash=Sha256Utils.ofText(json.valueToTree(hashInput).toString());var old=repository.request(key);
        if(old!=null){require(hash.equals(old.get("command_hash")),"请求标识已用于不同内容");return query.detail(number(old,"demand_id"));}
        colors.keySet().forEach(color->ColorSampleQuery.requireActive(jdbc,color));
        var input=new Create(raw.sourceType(),raw.sourceId(),sourceNo,raw.nature(),key,remark,colors.entrySet().stream().map(e->new Line(e.getKey(),e.getValue())).toList(),sourceRoundNo,sourceProcessId);
        long id=repository.create(input,nextDemandNo(),sourceNo,hash,specId);colors.forEach((color,grams)->repository.line(id,color,grams));return query.detail(id);
    }
    /** 需求单号沿用业务编号序列：INK-DEMAND- + yyMM + '-' + 4 位月流水；存量按最大号+1 兜底，创建后只读。 */
    String nextDemandNo() {
        String prefix="INK-DEMAND-"+LocalDate.now().format(DateTimeFormatter.ofPattern("yyMM"))+"-";
        long floor=query.nextDemandSequenceFloor(prefix);
        return sequences.generateBusinessNumberByType("INK_DEMAND","INK-DEMAND-","yyMM'-'",4,floor);
    }
    public void reserve(long lineId,Reserve input) {
        require(input!=null&&input.batchId()>0,"请选择油墨罐");positive(input.grams());String key=text(input.requestId(),64,"请求标识");
        var line=repository.line(lineId);lockSource(number(line,"demand_id"));
        var batch=ledger.lock(input.batchId());var head=repository.lock(number(line,"demand_id"));active(head);require(Nature.CONSUME.name().equals(head.get("nature")),"备货需求不允许预占");
        require(InkBatchStatus.AVAILABLE.name().equals(batch.status()),"该罐不可用");require(batch.colorNo().equals(line.get("color_no")),"罐色号与需求不一致");
        var old=repository.reservationRequest(key);if(old!=null){require(number(old,"line_id")==lineId&&number(old,"batch_id")==input.batchId()&&decimal(old,"grams").compareTo(input.grams())==0,"请求标识已用于不同预占");return;}
        var held=repository.reservations(input.batchId());BigDecimal total=held.stream().map(r->decimal(r,"grams").subtract(decimal(r,"used_grams"))).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal balance=balances.batches(batch.colorNo()).stream().filter(r->number(r,"batchId")==batch.batchId()).map(r->decimal(r,"balanceGrams")).findFirst().orElse(BigDecimal.ZERO);
        require(total.add(input.grams()).compareTo(balance)<=0,"超预占：该罐结存不足");
        var progress=progress(head,lineId);require(decimal(progress,"reservedGrams").add(input.grams()).compareTo(decimal(progress,"remainingGrams"))<=0,"预占超过需求未领用量");
        repository.reserve(lineId,new Reserve(input.batchId(),input.grams(),key));
    }
    /** 需求与实际出/入库流水多对多。CONSUME关联已过账OUT；REPLENISH显式关联待入库罐。 */
    public void allocate(long lineId,Allocate input) {
        require(input!=null,"缺少流水关联");positive(input.grams());String key=text(input.requestId(),64,"请求标识");
        var line=repository.line(lineId);lockSource(number(line,"demand_id"));
        InkLedgerRepository.Row flow=input.ledgerId()==null?null:ledger.find(input.ledgerId());
        Long batchId=input.batchId()!=null?input.batchId():flow==null?null:flow.batchId();require(batchId!=null&&batchId>0,"请选择油墨罐或实际流水");
        var batch=ledger.lock(batchId);var head=repository.lock(number(line,"demand_id"));active(head);
        require(batch.colorNo().equals(line.get("color_no")),"罐色号与需求不一致");
        var old=repository.allocationRequest(key);if(old!=null){require(number(old,"line_id")==lineId&&number(old,"batch_id")==batchId&&decimal(old,"grams").compareTo(input.grams())==0&&(Nature.REPLENISH.name().equals(head.get("nature"))||Objects.equals(old.get("ledger_id"),input.ledgerId())),"请求标识已用于不同流水关联");return;}
        var progress=progress(head,lineId);require(input.grams().compareTo(decimal(progress,"remainingGrams"))<=0,"关联量超过需求未完成量");
        boolean replenish=Nature.REPLENISH.name().equals(head.get("nature"));
        if(replenish) {
            require(input.ledgerId()==null,"备货请关联入库罐，由服务端识别真实IN流水");
            BigDecimal pending=repository.pending(batchId).stream().filter(r->number(r,"line_id")==lineId).map(r->decimal(r,"grams")).reduce(BigDecimal.ZERO,BigDecimal::add);
            require(pending.add(input.grams()).compareTo(decimal(progress,"remainingGrams"))<=0,"重复关联超过备货未入库量");
            repository.allocate(lineId,batchId,null,input.grams(),key);
            var inbound=ledger.activeInbound(batchId);if(inbound!=null)inboundPosted(new InkDemandEvents.InboundPosted(batchId,inbound.ledgerId()));
        } else {
            require(flow!=null&&flow.batchId()==batchId&&flow.type()==InkLedgerType.OUT&&!ledger.reversed(flow.ledgerId()),"请选择未红冲的真实领用OUT流水");
            if(Source.PRODUCTION_ORDER.name().equals(head.get("source_type")))require(Objects.equals(head.get("source_id"),flow.orderId()),"领用流水不属于需求工单");
            if(Source.ENGINEERING_SAMPLE.name().equals(head.get("source_type")))sampleSource().requireUsageMatches(head,line,batchId,flow.requestId());
            require(flow.colorNo().equals(line.get("color_no")),"流水色号与需求不一致");
            require(allocated(flow.ledgerId()).add(input.grams()).compareTo(flow.grams())<=0,"该领用流水已分配或分配量超出实际领用量");
            repository.allocate(lineId,batchId,flow.ledgerId(),input.grams(),key);repository.useReservations(lineId,batchId,input.grams());
            refresh(number(head,"demand_id"));
        }
    }
    public void inboundPosted(InkDemandEvents.InboundPosted event) {
        ledger.lock(event.batchId());var flow=ledger.find(event.ledgerId());require(flow.batchId()==event.batchId()&&flow.type()==InkLedgerType.IN,"入库通知流水无效");
        for(var planned:repository.pending(event.batchId())) {
            var line=repository.line(number(planned,"line_id"));var head=repository.lock(number(line,"demand_id"));
            if(Status.CLOSED.name().equals(head.get("status")))continue;
            require(Nature.REPLENISH.name().equals(head.get("nature"))&&flow.colorNo().equals(line.get("color_no")),"备货关联与实际入库不一致");
            BigDecimal grams=decimal(planned,"grams");require(allocated(flow.ledgerId()).add(grams).compareTo(flow.grams())<=0,"关联备货总量超过实际入库量");
            repository.post(number(planned,"allocation_id"),flow.ledgerId());refresh(number(head,"demand_id"));
        }
    }
    public void cancelOrder(long orderId){repository.closeOrder(orderId);}
    public void closeSample(long sampleOrderId,Integer roundNo,String reason){repository.closeSample(sampleOrderId,roundNo,reason);}
    public void refreshByLine(long lineId){var line=repository.line(lineId);refresh(number(line,"demand_id"));}
    public Map<String,Object> sampleLineContext(long lineId,long sampleOrderId,int roundNo,long processId) {
        var line=query.sampleLineContext(lineId);
        require(line!=null,"打样需求行不存在");
        require(Source.ENGINEERING_SAMPLE.name().equals(line.get("sourceType")),"需求不是打样来源");
        require(sameNumber(line.get("sourceId"),sampleOrderId)&&sameNumber(line.get("sourceRoundNo"),roundNo)&&sameNumber(line.get("sourceProcessId"),processId),"打样需求行不属于该样品单当前轮次或印刷工序");
        require(Nature.CONSUME.name().equals(line.get("nature")),"打样油墨只支持消耗需求");
        require(!Status.CLOSED.name().equals(line.get("status")),"需求已关闭，不能继续领用");
        return line;
    }
    public void close(long id,String reason) {var head=repository.source(id);if(!Source.ENGINEERING_SAMPLE.name().equals(head.get("source_type")))lockSource(id);repository.lock(id);repository.close(id,text(reason,300,"关闭原因"),SecurityUtils.getUsername());}

    // ===== 009：合并调墨 + 领用回填 =====

    /** 合并调墨预检：勾选同色号、未关闭的消耗需求行，按色号汇总建议克数；只读，不落库。 */
    public Map<String,Object> mixPlan(MixPlan input) {
        var plan=plan(input==null?null:input.lineIds());
        var view=new LinkedHashMap<String,Object>();
        view.put("colorNo",plan.colorNo());view.put("suggestedGrams",plan.grams());view.put("lines",plan.lines());
        return view;
    }

    /**
     * 合并调墨：调用调配单创建入口（唯一入库凭据，只生成一张调配单/一次入库），
     * 同一事务内按参与需求行的可调配余量写 PLANNED 分配。requestId 重放直接返回原批次。
     */
    public Map<String,Object> mixCreate(MixCreate input) {
        require(input!=null&&input.batch()!=null&&input.mix()!=null,"缺少合并调墨内容");
        String key=mixKey(input.mix().requestId());
        Long existing=repository.mixBatch(key);
        if(existing!=null){
            var requested=input.mix().lineIds();
            require(requested!=null&&!requested.isEmpty(),"请勾选1至100条消耗需求行");
            require(new HashSet<>(repository.mixLines(key)).equals(new HashSet<>(requested)),"请求标识已用于不同合并内容");
            var replay=new LinkedHashMap<String,Object>();replay.put("batchId",existing);replay.put("replayed",true);return replay;
        }
        var plan=plan(input.mix().lineIds());
        require(InkBatchService.color(input.batch().colorNo()).equals(plan.colorNo()),"调配色号必须与合并需求一致");
        var created=batchService.create(input.batch());
        long batchId=created.path("batchId").asLong();BigDecimal inbound=created.path("totalGrams").decimalValue();
        // 实调总重可能小于合并需求合计（先调一罐、余量补调）：按需求行顺序分配，装不下的留待下一次合并。
        BigDecimal planned=BigDecimal.ZERO,capacity=inbound;
        for(var line:plan.lines()) {
            if(capacity.signum()<=0)break;
            BigDecimal take=decimal(line,"mixableGrams").min(capacity);
            if(take.signum()<=0)continue;
            repository.allocate(number(line,"lineId"),batchId,null,take,key+":"+number(line,"lineId"));
            planned=planned.add(take);capacity=capacity.subtract(take);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("batchId",batchId);result.put("batchNo",created.path("batchNo").asText());result.put("colorNo",plan.colorNo());
        result.put("plannedGrams",planned);result.put("lines",plan.lines());result.put("replayed",false);
        return result;
    }

    /**
     * 领用回填：工单已写 OUT 流水后，按 order_id 找到该工单同色号消耗需求行，
     * 先把该批次的 PLANNED 分配转 POSTED 并挂 ledger_id，再按预占核销；不写第二条 OUT。
     */
    public Map<String,Object> usageRecorded(long orderId,long batchId,String requestId,BigDecimal grams) {
        var flow=ledger.findByRequest(requestId);
        require(flow!=null&&flow.orderId()!=null&&flow.orderId()==orderId&&flow.batchId()==batchId&&flow.type()==InkLedgerType.OUT&&!ledger.reversed(flow.ledgerId()),"领用流水与本次登记不一致，不能回填需求");
        require(grams!=null&&flow.grams().compareTo(grams)==0,"领用流水克数不一致，不能回填需求");
        String color=ColorCode.normalize(flow.colorNo());
        var result=new LinkedHashMap<String,Object>();
        var backfilled=new ArrayList<Map<String,Object>>();BigDecimal total=BigDecimal.ZERO;
        var heads=repository.orderConsumeDemands(orderId);
        if(heads.isEmpty()){result.put("backfilledGrams",total);result.put("lines",backfilled);return result;}
        var matching=new ArrayList<Map<String,Object>>();var headById=new HashMap<Long,Map<String,Object>>();
        boolean anyOpen=false,anyClosed=false;
        for(var head:heads) {
            long demandId=number(head,"demand_id");var own=repository.lines(demandId,color);
            if(own.isEmpty())continue;
            if(Status.CLOSED.name().equals(head.get("status")))anyClosed=true;else anyOpen=true;
            headById.put(demandId,head);matching.addAll(own);
        }
        require(anyOpen||!anyClosed,"需求已关闭，不能领用");
        BigDecimal available=flow.grams().subtract(allocated(flow.ledgerId())).max(BigDecimal.ZERO);
        for(var line:matching) {
            if(available.signum()<=0)break;
            long lineId=number(line,"line_id"),demandId=number(line,"demand_id");var head=headById.get(demandId);
            if(head==null||Status.CLOSED.name().equals(head.get("status")))continue;
            BigDecimal remaining=decimal(line,"demand_grams").subtract(query.posted(lineId)).max(BigDecimal.ZERO);
            if(remaining.signum()<=0)continue;
            BigDecimal posted=postLine(lineId,batchId,flow.ledgerId(),available.min(remaining));
            if(posted.signum()<=0)continue;
            // 预占先按 used_grams 核销；领用后已满足的行释放剩余预占（未用完释放）。
            repository.useReservations(lineId,batchId,posted);
            if(decimal(line,"demand_grams").subtract(query.posted(lineId)).signum()<=0)repository.releaseReservations(lineId,"需求已满足，释放剩余预占");
            refresh(demandId);
            available=available.subtract(posted);total=total.add(posted);
            var item=new LinkedHashMap<String,Object>();
            item.put("lineId",lineId);item.put("demandId",demandId);item.put("demandNo",head.get("demand_no"));item.put("grams",posted);
            backfilled.add(item);
        }
        result.put("backfilledGrams",total);result.put("lines",backfilled);
        return result;
    }

    /** 合并计划：锁住参与需求头（按ID升序），校验同色号/消耗/未关闭/工单未取消，并汇总可调配余量。 */
    private record Plan(String colorNo,BigDecimal grams,List<Map<String,Object>> lines) {}
    private Plan plan(List<Long> raw) {
        require(raw!=null&&!raw.isEmpty()&&raw.size()<=100,"请勾选1至100条消耗需求行");
        var ids=raw.stream().filter(Objects::nonNull).distinct().sorted().toList();
        require(ids.size()==raw.size(),"需求行不能重复或为空");
        var rows=new ArrayList<Map<String,Object>>();for(long id:ids)rows.add(repository.line(id));
        var heads=repository.lockHeads(rows.stream().map(r->number(r,"demand_id")).toList());
        Map<Long,Map<String,Object>> headMap=new HashMap<>();for(var head:heads)headMap.put(number(head,"demand_id"),head);
        String color=null;BigDecimal total=BigDecimal.ZERO;var planLines=new ArrayList<Map<String,Object>>();
        for(var row:rows) {
            long lineId=number(row,"line_id"),demandId=number(row,"demand_id");var head=headMap.get(demandId);
            require(head!=null,"需求行不存在或已删除");
            String lineColor=ColorCode.normalize(Objects.toString(row.get("color_no"),""));
            require(!lineColor.isEmpty(),"需求行色号为空");
            if(color==null)color=lineColor;else require(color.equals(lineColor),"只能合并同一色号的消耗需求，不能跨色号");
            require(Nature.CONSUME.name().equals(head.get("nature")),"备货需求不参与合并调墨");
            String status=Objects.toString(head.get("status"),"");
            require(Status.OPEN.name().equals(status)||Status.PARTIAL.name().equals(status),"只有待处理/部分满足的消耗需求可以合并调墨");
            if(Source.PRODUCTION_ORDER.name().equals(head.get("source_type")))require(!cancelled(repository.order(number(head,"source_id"))),"工单已取消，不能合并调墨");
            BigDecimal demand=decimal(row,"demand_grams"),done=query.posted(lineId),planned=query.planned(lineId);
            BigDecimal remaining=demand.subtract(done).max(BigDecimal.ZERO);
            BigDecimal mixable=remaining.subtract(planned).max(BigDecimal.ZERO);
            require(mixable.signum()>0,"需求行 "+head.get("demand_no")+" 无可调配余量"+(planned.signum()>0?"：已调配待领用 "+plain(planned)+" g 已占满需求余量":""));
            total=total.add(mixable);
            var item=new LinkedHashMap<String,Object>();
            item.put("lineId",lineId);item.put("demandId",demandId);item.put("demandNo",head.get("demand_no"));
            item.put("sourceNo",head.get("source_no"));item.put("colorNo",lineColor);
            item.put("demandGrams",demand);item.put("postedGrams",done);item.put("plannedGrams",planned);
            item.put("remainingGrams",remaining);item.put("mixableGrams",mixable);
            planLines.add(item);
        }
        return new Plan(color,total,planLines);
    }

    /** 先消耗该批次已规划分配（一罐可分批领给多条需求），不足部分补一条已过账分配；同一流水不重复挂同一行。 */
    private BigDecimal postLine(long line,long batch,long ledger,BigDecimal amount) {
        BigDecimal left=amount,posted=BigDecimal.ZERO;
        for(var planned:repository.plannedAllocations(line,batch)) {
            if(left.signum()<=0)break;
            BigDecimal grams=decimal(planned,"grams");long id=number(planned,"allocation_id");
            if(grams.compareTo(left)<=0){repository.post(id,ledger);left=left.subtract(grams);posted=posted.add(grams);}
            else {
                repository.shrinkPlanned(id,left);
                String key="INK-BF-"+ledger+"-"+line+"-"+id;
                if(repository.allocationRequest(key)==null)repository.allocate(line,batch,ledger,left,key);
                posted=posted.add(left);left=BigDecimal.ZERO;
            }
        }
        if(left.signum()>0) {
            String key="INK-BF-"+ledger+"-"+line;
            if(repository.allocationRequest(key)==null)repository.allocate(line,batch,ledger,left,key);
            posted=posted.add(left);
        }
        return posted;
    }

    private void refresh(long id){repository.status(id,Status.valueOf(query.detail(id).get("status").toString()));}
    private BigDecimal allocated(long ledgerId) {
        return repository.allocated(ledgerId);
    }
    private Map<String,Object> progress(Map<String,Object> head,long line) {return InkDemandQuery.lines(query.detail(number(head,"demand_id"))).stream().filter(r->number(r,"lineId")==line).findFirst().orElseThrow();}
    private void lockSource(long id) {
        var h=repository.source(id);
        if(Source.PRODUCTION_ORDER.name().equals(h.get("source_type")))require(!cancelled(repository.order(number(h,"source_id"))),"工单已取消，不能继续操作需求");
        if(Source.ENGINEERING_SAMPLE.name().equals(h.get("source_type"))&&h.get("source_id")!=null)sampleSource().requireOperableSource(h);
    }
    private boolean sameNumber(Object value,long expected){return value instanceof Number n&&n.longValue()==expected;}
    private boolean cancelled(Map<String,Object> order){return ProductionOrderStatusEnum.CANCELLED.getValue().equals(((Number)order.get("order_status")).intValue());}
    private void active(Map<String,Object> head){require(!Status.CLOSED.name().equals(head.get("status")),"需求已关闭");}
    private void positive(BigDecimal grams){require(grams!=null&&grams.signum()>0&&grams.scale()<=3&&grams.setScale(3).precision()<=15,"重量须大于0，单位克，最多3位小数");}
    private String mixKey(String raw){String key=Objects.toString(raw,"").trim();require(key.matches("[A-Za-z0-9_-]{8,64}"),"合并调墨请求标识格式无效");return key;}
    private String plain(BigDecimal value){return value.stripTrailingZeros().toPlainString();}
    private String text(String raw,int max,String label){String value=Objects.toString(raw,"").trim();require(!value.isEmpty()&&value.length()<=max,label+"必填且最多"+max+"字");return value;}
}
