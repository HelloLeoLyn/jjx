package com.jjx.engineering.printing.artwork;

import com.jjx.event.PrintingEventDelivery;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;

/** 每日汇总的调度接入方法；本类不启动或注册任何调度。 */
@Service
@RequiredArgsConstructor
public class FilmRequestReminderService {
    private final JdbcTemplate db;
    private final PrintingEventDelivery delivery;
    @Transactional
    public Map<String,Object> daily() {return summarize(LocalDate.now(ZoneId.of("Asia/Shanghai")));}
    Map<String,Object> summarize(LocalDate day) {
        var rows=FilmRequestReminderGuard.pending(db,day,null);
        if(rows.isEmpty()) return Map.of("requests",0,"recipients",0);
        var operators=new LinkedHashSet<>(delivery.configuredReceivers("printing.film.overdue"));
        var recipients=new LinkedHashMap<Long,List<Map<String,Object>>>();
        for(long operator:operators) recipients.put(operator,new ArrayList<>(rows));
        var owners=rows.stream().map(row->Objects.toString(row.get("owner"),"")).filter(name->!name.isBlank()).distinct().toList();
        if(!owners.isEmpty()) for(var user:db.queryForList("SELECT user_id,user_name FROM sys_user WHERE status='0' AND del_flag='0' AND user_name IN ("+String.join(",",Collections.nCopies(owners.size(),"?"))+")",owners.toArray())) {
            long id=((Number)user.get("user_id")).longValue();
            recipients.computeIfAbsent(id,key->rows.stream().filter(row->Objects.equals(row.get("owner"),user.get("user_name"))).toList());
        }
        for(var entry:recipients.entrySet()) {
            long remaining=entry.getValue().stream().mapToLong(row->((Number)row.get("remaining")).longValue()).sum();
            delivery.queue("printing.film.overdue",entry.getKey(),day.toString(),Map.of("bizNo",day.toString(),"date",day.toString(),"requestCount",entry.getValue().size(),"remainingQuantity",remaining,"directOnly",true,"receiverIds",List.of(entry.getKey()),"requestIds",entry.getValue().stream().map(row->row.get("requestId")).toList(),"validUntil",day.plusDays(1).atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant().toString()));
        }
        return Map.of("requests",rows.size(),"recipients",recipients.size());
    }
}
