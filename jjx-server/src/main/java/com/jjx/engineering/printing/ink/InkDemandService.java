package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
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
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public Map<String,Object> create(Create raw) {
        require(raw!=null&&raw.sourceType()!=null&&raw.nature()!=null,"请选择来源和需求性质");
        require(raw.lines()!=null&&!raw.lines().isEmpty()&&raw.lines().size()<=100,"需求须有1至100行");
        String key=text(raw.requestId(),64,"请求标识"),remark=Objects.toString(raw.remark(),"").trim();require(remark.length()<=500,"备注最多500字");
        Map<String,BigDecimal> colors=new TreeMap<>();
        for(var line:raw.lines()){require(line!=null,"需求行不能为空");String color=ColorCode.normalize(line.colorNo());positive(line.grams());require(!colors.containsKey(color),"色号不能重复");colors.put(color,line.grams().setScale(3));}
        String sourceNo=Objects.toString(raw.sourceNo(),"").trim();Long specId=null;
        if(raw.sourceType()==Source.PRODUCTION_ORDER) {
            require(raw.sourceId()!=null&&raw.sourceId()>0,"请选择生产工单");var order=repository.order(raw.sourceId());
            require("WORK_ORDER".equals(order.get("order_type")),"请选择生产工单，不能选择计划");require(!cancelled(order),"工单已取消");
            require(query.orderColors(raw.sourceId()).equals(colors.keySet()),"工单色号必须完整取自该工单冻结规范，不能手填或遗漏");
            sourceNo=Objects.toString(order.get("order_no"),"");specId=order.get("work_spec_version_id")==null?null:number(order,"work_spec_version_id");
        } else if(raw.sourceType()==Source.ENGINEERING_SAMPLE) sourceNo=text(sourceNo,100,"打样来源单号");
        require(sourceNo.length()<=100,"来源单号最多100字");require(raw.sourceId()==null||raw.sourceId()>0,"来源ID无效");
        var input=new Create(raw.sourceType(),raw.sourceId(),sourceNo,raw.nature(),key,remark,colors.entrySet().stream().map(e->new Line(e.getKey(),e.getValue())).toList());
        String hash=Sha256Utils.ofText(json.valueToTree(input).toString());var old=repository.request(key);
        if(old!=null){require(hash.equals(old.get("command_hash")),"请求标识已用于不同内容");return query.detail(number(old,"demand_id"));}
        colors.keySet().forEach(color->ColorSampleQuery.requireActive(jdbc,color));
        long id=repository.create(input,sourceNo,hash,specId);colors.forEach((color,grams)->repository.line(id,color,grams));return query.detail(id);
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
    public void close(long id,String reason) {lockSource(id);repository.lock(id);repository.close(id,text(reason,300,"关闭原因"),SecurityUtils.getUsername());}
    private void refresh(long id){repository.status(id,Status.valueOf(query.detail(id).get("status").toString()));}
    private BigDecimal allocated(long ledgerId) {
        return repository.allocated(ledgerId);
    }
    private Map<String,Object> progress(Map<String,Object> head,long line) {return InkDemandQuery.lines(query.detail(number(head,"demand_id"))).stream().filter(r->number(r,"lineId")==line).findFirst().orElseThrow();}
    private void lockSource(long id) {
        var h=repository.source(id);
        if(Source.PRODUCTION_ORDER.name().equals(h.get("source_type")))require(!cancelled(repository.order(number(h,"source_id"))),"工单已取消，不能继续操作需求");
    }
    private boolean cancelled(Map<String,Object> order){return ProductionOrderStatusEnum.CANCELLED.getValue().equals(((Number)order.get("order_status")).intValue());}
    private void active(Map<String,Object> head){require(!Status.CLOSED.name().equals(head.get("status")),"需求已关闭");}
    private void positive(BigDecimal grams){require(grams!=null&&grams.signum()>0&&grams.scale()<=3&&grams.setScale(3).precision()<=15,"重量须大于0，单位克，最多3位小数");}
    private String text(String raw,int max,String label){String value=Objects.toString(raw,"").trim();require(!value.isEmpty()&&value.length()<=max,label+"必填且最多"+max+"字");return value;}
}
