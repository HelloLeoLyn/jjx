package com.jjx.engineering.printing.artwork;

import com.jjx.event.EventPublishSupport;
import com.jjx.event.PrintingEventDelivery;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ArtworkWorkflowNotifications {
    private final JdbcTemplate db;
    private final PrintingEventDelivery delivery;
    public void after(String action,long versionId,String requestId,String reason,String actor) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if(!Set.of("submit","approve","reject","release").contains(action)) return;
        var version=db.queryForMap("SELECT a.artwork_no,v.version_no FROM print_artwork_version v JOIN print_artwork a ON a.artwork_id=v.artwork_id WHERE v.version_id=?",versionId);
        var body=EventPublishSupport.payload("printing",versionId,version.get("artwork_no")+" / "+version.get("version_no"));
        body.put("versionNo",version.get("version_no"));body.put("reason",Objects.toString(reason,""));
        if(action.equals("submit")) {
            delivery.complete(List.of("printing.film.rejected"),versionId,actor);
            delivery.queue("printing.film.review",versionId,requestId,body);
        } else {
            if(action.equals("approve") || action.equals("reject")) delivery.complete(List.of("printing.film.review"),versionId,actor);
            if(action.equals("approve")) delivery.queue("printing.film.publish",versionId,requestId,body);
            else {
                if(action.equals("release")) delivery.complete(List.of("printing.film.publish"),versionId,actor);
                var submitters=db.queryForList("SELECT operator FROM engineering_resource_maintenance WHERE resource_type='ARTWORK_VERSION' AND resource_id=? AND action_type='submit' AND result_snapshot IS NOT NULL ORDER BY maintenance_id DESC LIMIT 1",String.class,versionId);
                body.put("directOnly",true);
                body.put("receiverIds",submitters.isEmpty()?List.of():db.queryForList("SELECT user_id FROM sys_user WHERE user_name=? AND status='0' AND del_flag='0'",Long.class,submitters.getFirst()));
                delivery.queue(action.equals("reject")?"printing.film.rejected":"printing.film.released",versionId,requestId,body);
            }
        }
    }
}
