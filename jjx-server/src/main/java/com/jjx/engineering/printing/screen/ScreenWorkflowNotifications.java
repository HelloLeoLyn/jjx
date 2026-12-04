package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.PrintingDemandRecipients;
import com.jjx.event.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Slf4j
@Service
public class ScreenWorkflowNotifications {
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmDemandService filmDemand;
    private final JdbcTemplate db;private final PrintingEventDelivery delivery;private final PrintingDemandRecipients demand;private final ObjectMapper json;private final ScreenService screens;
    public ScreenWorkflowNotifications(JdbcTemplate db,PrintingEventDelivery delivery,PrintingDemandRecipients demand,ObjectMapper json,@Lazy ScreenService screens){this.db=db;this.delivery=delivery;this.demand=demand;this.json=json;this.screens=screens;}
    public void after(String action,long plateId,String cycle,String reason,String actor) {
        if(!Set.of("create","fail","release","wash","scrap").contains(action)) return;
        var plate=db.queryForMap("SELECT plate_no,version_id,sources_json,create_by FROM engineering_screen_plate WHERE plate_id=?",plateId);
        var body=EventPublishSupport.payload("printing",plateId,plate.get("plate_no").toString());body.put("reason",Objects.toString(reason,""));
        if(action.equals("wash")||action.equals("scrap")){filmDemand.resourceChanged(plateId,action,actor);return;}
        if(action.equals("create")) delivery.queue("printing.plate.inspect",plateId,cycle,body);
        else {
            delivery.complete(action.equals("release")?List.of("printing.plate.inspect","printing.plate.failed"):List.of("printing.plate.inspect"),plateId,actor);
            body.put("directOnly",true);body.put("receiverIds",db.queryForList("SELECT user_id FROM sys_user WHERE user_name=? AND status='0' AND del_flag='0'",Long.class,plate.get("create_by")));
            delivery.queue(action.equals("fail")?"printing.plate.failed":"printing.plate.released",plateId,cycle,body); // case-gate-allow: 网版动作 release/fail，非质检结果
            if(action.equals("fail")) filmDemand.resourceChanged(plateId,"fail",actor);
            if(action.equals("release")) {
                if(plate.get("version_id")==null){filmDemand.released(plateId,cycle,plate.get("plate_no").toString(),actor);return;}
                var versions=new LinkedHashSet<Long>();versions.add(((Number)plate.get("version_id")).longValue());
                try{if(plate.get("sources_json")!=null) for(var source:json.readTree(plate.get("sources_json").toString())) versions.add(source.path("versionId").asLong());}
                catch(com.fasterxml.jackson.core.JsonProcessingException error){throw new BusinessException("网版来源格式异常");}
                var rows=demand.requirements(versions,true);
                var counter=screens.usablePlateCounter(rows.stream().map(row->((Number)row.get("versionId")).longValue()).distinct().toList());
                var orders=new LinkedHashMap<Long,List<Map<String,Object>>>();
                for(var row:rows) {
                    if(row.get("requirements")==null) continue;
                    try{if(counter.apply(((Number)row.get("versionId")).longValue(),row.get("requirements").toString())>0) orders.computeIfAbsent(((Number)row.get("orderId")).longValue(),key->new ArrayList<>()).add(row);}
                    catch(BusinessException error){log.warn("工单冻结要求无法核对，保留缺口 order={}",row.get("orderId"),error);}
                }
                for(var order:orders.entrySet()) {
                    var next=EventPublishSupport.payload("printing",order.getKey(),order.getValue().getFirst().get("orderNo").toString());
                    next.put("directOnly",true);next.put("receiverIds",demand.users(order.getValue()));next.put("plateNo",plate.get("plate_no"));next.put("processCount",order.getValue().size());
                    delivery.queue("printing.plate.ready",order.getKey(),cycle,next);
                }
            }
        }
    }
}
