package com.jjx.engineering.printing.artwork;

import com.jjx.event.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
@RequiredArgsConstructor
public class FilmRequestWorkflowNotifications {
    private final JdbcTemplate db;
    private final PrintingEventDelivery delivery;
    private final PrintingDemandRecipients demand;
    public void after(boolean receipt,Map<String,Object> result,String cycle,String actor) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        long requestId=((Number)result.get("requestId")).longValue();
        long filmId=((Number)result.get("filmId")).longValue();
        var request=db.queryForMap("SELECT request_no,create_by FROM print_film_request WHERE request_id=?",requestId);
        var body=EventPublishSupport.payload("printing",requestId,request.get("request_no").toString());
        body.put("remainingQuantity",result.get("remainingQuantity"));body.put("receivedQuantity",result.get("receivedQuantity"));
        if(!receipt) delivery.queue("printing.film.requested",requestId,cycle,body);
        else {
            if(((Number)result.get("remainingQuantity")).intValue()==0) delivery.complete(List.of("printing.film.requested"),requestId,actor);
            body.put("directOnly",true);body.put("receiverIds",db.queryForList("SELECT user_id FROM sys_user WHERE user_name=? AND status='0' AND del_flag='0'",Long.class,request.get("create_by")));
            delivery.queue("printing.film.received",requestId,cycle,body);
            var orders=new LinkedHashMap<Long,List<Map<String,Object>>>();
            // 出片按菲林号（dev-20261201-018）：按该菲林号覆盖图案的版本找受影响工单。
            var artworkIds=db.queryForList("SELECT artwork_id FROM print_film_pattern WHERE film_id=? ORDER BY artwork_id",Long.class,filmId);
            if(!artworkIds.isEmpty()) {
                String marks=String.join(",",java.util.Collections.nCopies(artworkIds.size(),"?"));
                var versionIds=db.queryForList("SELECT version_id FROM print_artwork_version WHERE artwork_id IN ("+marks+")",
                        Long.class,artworkIds.toArray());
                if(!versionIds.isEmpty())
                    for(var row:demand.requirements(versionIds,true)) orders.computeIfAbsent(((Number)row.get("orderId")).longValue(),key->new ArrayList<>()).add(row);
            }
            for(var order:orders.entrySet()) {
                var next=EventPublishSupport.payload("printing",order.getKey(),order.getValue().getFirst().get("orderNo").toString());
                next.put("directOnly",true);next.put("receiverIds",demand.users(order.getValue()));next.put("requestNo",request.get("request_no"));
                delivery.queue("printing.film.arrived",order.getKey(),cycle,next);
            }
        }
    }
}
