package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.engineering.printing.artwork.PrintingDemandRecipients;
import com.jjx.event.EventPublishSupport;
import com.jjx.event.PrintingEventDelivery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;

/** 新模型缺口通知与处置影响，按未完成工单的冻结工序判断，批量读后组装，不追当前路线。 */
@Service
@RequiredArgsConstructor
public class FilmDemandService {
    private final FilmEngineeringQuery query;
    private final FilmEngineeringService bindings;
    private final FilmPlateService plates;
    private final PrintingDemandRecipients recipients;
    private final PrintingEventDelivery delivery;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private RoutePlateDemandService routeDemand;
    private long number(Object value){return value instanceof Number n?n.longValue():0;}
    private List<Map<String,Object>> requirements(Set<Long> required,boolean onlyOpen) {
        var orders=query.activeOrders();Set<Long> specIds=new LinkedHashSet<>(),orderIds=new LinkedHashSet<>();
        orders.forEach(row->{specIds.add(number(row.get("specVersionId")));orderIds.add(number(row.get("orderId")));});
        Map<Long,Object> snapshots=new HashMap<>();for(var row:query.snapshots(specIds))snapshots.put(number(row.get("specVersionId")),row.get("snapshotJson"));
        Map<String,Object> owners=new HashMap<>();for(var row:query.shortages(orderIds))owners.put(row.get("orderId")+":"+row.get("routingItemId"),row.get("owner"));
        List<Map<String,Object>> result=new ArrayList<>();
        for(var order:orders) {
            var snapshot=bindings.parse(Objects.toString(snapshots.get(number(order.get("specVersionId"))),null));
            for(var row:snapshot.path("printingItems"))if(row.path("filmId").asLong()>0) {
                var raw=row.path("filmStyleJson");var binding=bindings.frozen(row.path("filmId").asLong(),raw.isTextual()?raw.asText():raw.toString());
                if(Collections.disjoint(plates.styleIds(binding),required))continue;
                String key=order.get("orderId")+":"+row.path("routingItemId").asLong();if(onlyOpen && !owners.containsKey(key))continue;
                var item=new LinkedHashMap<>(order);item.put("routingItemId",row.path("routingItemId").asLong());
                item.put("binding",binding);item.put("requirements",row.path("requirements").deepCopy());
                Object owner=owners.get(key);item.put("owner",owner==null?order.get("owner"):owner);result.add(item);
            }
        }
        return result;
    }
    @SuppressWarnings("unchecked")
    public void released(long plateId,String cycle,String plateNo){ released(plateId,cycle,plateNo,null); }

    public void released(long plateId,String cycle,String plateNo,String actor) {
        var resource=query.plates(plateId);if(resource.isEmpty())return;
        var required=plates.sourceStyleIds(Objects.toString(resource.getFirst().get("sourcesJson"),null));
        var evaluator=plates.evaluator();Map<Long,List<Map<String,Object>>> orders=new LinkedHashMap<>();
        for(var row:requirements(required,true))if(evaluator.apply((com.fasterxml.jackson.databind.JsonNode)row.get("binding"),(com.fasterxml.jackson.databind.JsonNode)row.get("requirements")).stream().anyMatch(candidate->number(candidate.get("plateId"))==plateId))
            orders.computeIfAbsent(number(row.get("orderId")),id->new ArrayList<>()).add(row);
        for(var order:orders.entrySet()) {
            var body=EventPublishSupport.payload("printing",order.getKey(),order.getValue().getFirst().get("orderNo").toString());
            body.put("directOnly",true);body.put("receiverIds",recipients.users(order.getValue()));body.put("plateNo",plateNo);body.put("processCount",order.getValue().size());
            delivery.queue("printing.plate.ready",order.getKey(),cycle,body);
        }
        if(routeDemand!=null) routeDemand.closedForStyles(required,actor);
    }
    /** 网版洗版/报废/检验失败后，按该版覆盖的样式重算路线缺版提醒。 */
    public void resourceChanged(long plateId,String action,String actor) {
        var resource=query.plates(plateId);if(resource.isEmpty())return;
        var styleIds=plates.sourceStyleIds(Objects.toString(resource.getFirst().get("sourcesJson"),null));
        if(routeDemand!=null) routeDemand.resourceChanged(styleIds,plateId,action,actor);
    }

    public Map<String,Object> impact(long plateId) {
        var resource=query.plates(plateId);if(resource.isEmpty())throw new com.jjx.common.exception.BusinessException("网版不存在");
        var required=plates.sourceStyleIds(Objects.toString(resource.getFirst().get("sourcesJson"),null));
        var evaluator=plates.evaluator();List<Map<String,Object>> gaps=new ArrayList<>();
        for(var row:requirements(required,false)) {
            var candidates=evaluator.apply((com.fasterxml.jackson.databind.JsonNode)row.get("binding"),(com.fasterxml.jackson.databind.JsonNode)row.get("requirements"));
            if(!candidates.isEmpty() && candidates.stream().allMatch(plate->number(plate.get("plateId"))==plateId)) {
                var gap=new LinkedHashMap<>(row);gap.put("availableBefore",candidates.size());gap.put("availableAfter",0);gaps.add(gap);
            }
        }
        var result=new LinkedHashMap<String,Object>();result.put("model","FILM");result.put("plateId",plateId);result.put("gaps",gaps);
        result.put("unverified",List.of());result.put("orderIds",gaps.stream().map(row->row.get("orderId")).distinct().toList());
        try{result.put("impactToken",Sha256Utils.ofText(json.writeValueAsString(result)));}catch(Exception e){throw new IllegalStateException("影响凭证无法生成",e);}
        return result;
    }
    @SuppressWarnings("unchecked")
    public void after(Map<String,Object> preview,String cycle,String resourceNo) {
        var evaluator=plates.evaluator();Map<Long,List<Map<String,Object>>> orders=new LinkedHashMap<>();
        for(var row:(List<Map<String,Object>>)preview.get("gaps"))if(evaluator.apply((com.fasterxml.jackson.databind.JsonNode)row.get("binding"),(com.fasterxml.jackson.databind.JsonNode)row.get("requirements")).isEmpty())
            orders.computeIfAbsent(number(row.get("orderId")),id->new ArrayList<>()).add(row);
        for(var order:orders.entrySet()) {
            var body=EventPublishSupport.payload("printing",order.getKey(),order.getValue().getFirst().get("orderNo").toString());
            body.put("resourceNo",resourceNo);body.put("processCount",order.getValue().size());body.put("directOnly",true);body.put("receiverIds",recipients.users(order.getValue()));
            delivery.queue("printing.resource.unavailable",order.getKey(),cycle+":"+resourceNo,body);
        }
    }
}
