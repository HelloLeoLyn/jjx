package com.jjx.engineering.printing.artwork;
import com.jjx.event.PrintingNoticeGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.time.LocalDate;
import java.util.*;

@Component
@RequiredArgsConstructor
public class FilmRequestReminderGuard implements PrintingNoticeGuard {
    private final JdbcTemplate db;
    public boolean supports(String event){return "printing.film.overdue".equals(event);}
    public boolean refresh(Map<String,Object> body) {
        if(!(body.get("requestIds") instanceof Collection<?> values) || values.isEmpty()) return false;
        var ids=values.stream().map(value->Long.valueOf(value.toString())).toList();
        var rows=pending(db,LocalDate.parse(body.get("date").toString()),ids);
        body.put("requestCount",rows.size());body.put("remainingQuantity",rows.stream().mapToLong(row->((Number)row.get("remaining")).longValue()).sum());
        return !rows.isEmpty();
    }
    static List<Map<String,Object>> pending(JdbcTemplate db,LocalDate day,List<Long> ids) {
        var args=new ArrayList<Object>();args.add(day);if(ids!=null) args.addAll(ids);
        return db.queryForList("""
            SELECT r.request_id AS requestId,r.create_by AS owner,r.requested_quantity-COUNT(f.film_id) AS remaining
            FROM print_film_request r LEFT JOIN print_film_copy f ON f.film_request_id=r.request_id
            WHERE r.due_date<?
            """+(ids==null?"":" AND r.request_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")")+
            " GROUP BY r.request_id,r.create_by,r.requested_quantity HAVING remaining>0",args.toArray());
    }
}
