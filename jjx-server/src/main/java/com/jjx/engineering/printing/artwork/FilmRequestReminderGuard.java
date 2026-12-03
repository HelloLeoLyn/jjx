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
    public boolean refresh(Map<String,Object> body) { return false; }
    static List<Map<String,Object>> pending(JdbcTemplate db,LocalDate day,List<Long> ids) {
        return List.of(); // 已退役申请不再生成提醒，新底片提醒由新链路负责。
    }
}
