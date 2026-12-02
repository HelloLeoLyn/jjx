package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.event.*;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 比较同一候选快照中处置前后的可用性；只看未完成工单的冻结工序。 */
@Service
public class PrintingResourceImpact {
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmDemandService filmDemand;
    private final JdbcTemplate db;private final ObjectMapper json;private final ScreenService screens;private final PrintingDemandRecipients demand;private final PrintingEventDelivery delivery;
    public PrintingResourceImpact(JdbcTemplate db,ObjectMapper json,@Lazy ScreenService screens,PrintingDemandRecipients demand,PrintingEventDelivery delivery){this.db=db;this.json=json;this.screens=screens;this.demand=demand;this.delivery=delivery;}
    @Transactional(readOnly=true)
    public Map<String,Object> plate(long plateId) {
        var plates=db.queryForList("SELECT version_id,sources_json,revision FROM engineering_screen_plate WHERE plate_id=? AND v2_registered=1",plateId);
        if(plates.isEmpty()) throw new BusinessException(404,"网版不存在");
        var plate=plates.getFirst();if(plate.get("version_id")==null)return filmDemand.impact(plateId);
        var versions=new LinkedHashSet<Long>();versions.add(((Number)plate.get("version_id")).longValue());
        try{if(plate.get("sources_json")!=null) for(var source:json.readTree(plate.get("sources_json").toString())) if(source.path("versionId").asLong()>0) versions.add(source.path("versionId").asLong());}
        catch(com.fasterxml.jackson.core.JsonProcessingException error){throw new BusinessException("网版来源格式异常");}
        var result=compare(versions,plateId,Set.of());result.put("plateRevision",plate.get("revision"));
        result.put("impactToken",digest(List.of(plateId,plate.get("revision"),result.get("gaps"),result.get("unverified"))));
        return result;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> version(long versionId){return compare(Set.of(versionId),null,Set.of(versionId));}
    private Map<String,Object> compare(Collection<Long> sources,Long excludedPlate,Set<Long> disabledVersions) {
        var rows=demand.requirements(sources,false);
        var comparison=screens.compareUsablePlates(rows.stream().map(row->((Number)row.get("versionId")).longValue()).distinct().toList(),excludedPlate,disabledVersions);
        var gaps=new ArrayList<Map<String,Object>>();var unknown=new ArrayList<Map<String,Object>>();
        for(var row:rows) {
            try {
                if(row.get("requirements")==null) throw new BusinessException("冻结工序缺少印刷要求");
                long version=((Number)row.get("versionId")).longValue();String requirements=row.get("requirements").toString();
                int before=comparison.current().apply(version,requirements),after=comparison.excluding().apply(version,requirements);
                if(before>0 && after==0){var gap=new LinkedHashMap<>(row);gap.put("availableBefore",before);gap.put("availableAfter",after);gaps.add(gap);}
            } catch(BusinessException error){var issue=new LinkedHashMap<>(row);issue.put("error",error.getMessage());unknown.add(issue);}
        }
        Comparator<Map<String,Object>> order=Comparator.comparingLong((Map<String,Object> row)->((Number)row.get("orderId")).longValue()).thenComparingLong(row->((Number)row.get("routingItemId")).longValue());
        gaps.sort(order);unknown.sort(order);
        var result=new LinkedHashMap<String,Object>();result.put("gaps",gaps);result.put("unverified",unknown);
        result.put("orderIds",gaps.stream().map(row->row.get("orderId")).distinct().toList());return result;
    }
    @SuppressWarnings("unchecked")
    public void after(Map<String,Object> preview,String cycle,String resourceNo) {
        if("FILM".equals(preview.get("model"))){filmDemand.after(preview,cycle,resourceNo);return;}
        var rows=(List<Map<String,Object>>)preview.get("gaps");if(rows.isEmpty()) return;
        var counter=screens.usablePlateCounter(rows.stream().map(row->((Number)row.get("versionId")).longValue()).distinct().toList());
        var orders=new LinkedHashMap<Long,List<Map<String,Object>>>();
        for(var row:rows) if(counter.apply(((Number)row.get("versionId")).longValue(),row.get("requirements").toString())==0)
            orders.computeIfAbsent(((Number)row.get("orderId")).longValue(),key->new ArrayList<>()).add(row);
        for(var order:orders.entrySet()) {
            var body=EventPublishSupport.payload("printing",order.getKey(),order.getValue().getFirst().get("orderNo").toString());
            body.put("resourceNo",resourceNo);body.put("processCount",order.getValue().size());body.put("directOnly",true);body.put("receiverIds",demand.users(order.getValue()));
            delivery.queue("printing.resource.unavailable",order.getKey(),cycle+":"+resourceNo,body);
        }
    }
    private String digest(Object value){try{return Sha256Utils.ofText(json.writeValueAsString(value));}catch(Exception error){throw new IllegalStateException("影响凭证无法生成",error);}}
}
