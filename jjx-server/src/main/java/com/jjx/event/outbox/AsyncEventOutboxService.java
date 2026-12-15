package com.jjx.event.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.system.enums.AsyncEventStatusEnum;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 审核后处理异步事件 outbox（dev-20261215-003）。
 *
 * <p>业务事务内只写事件行，独立 worker 在独立事务中执行副作用；
 * 同一 dedupe_key 的待处理/处理中事件由 active_key 唯一键合并，成功后允许再次入队。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncEventOutboxService {

    public static final String ORDER_APPROVED = "order.approved";
    public static final String ORDER_CONFIRMED = "order.confirmed";
    public static final String ORDER_SHORTAGE_RECHECK = "order.shortage.recheck";
    public static final String ORDER_SAMPLE_CREATE = "order.sample.create";
    public static final String ORDER_WORKITEM_DISPATCH = "order.workitem.dispatch";
    public static final String ORDER_STOCK_RESERVE = "order.stock.reserve";
    public static final String SHORTAGE_GLOBAL_DIRTY = "shortage.global.dirty";

    private static final int MAX_RETRY = 5;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /** 在当前事务内入队；同 dedupe_key 已有待处理/处理中事件时合并。 */
    public void enqueue(String eventCode, String bizType, Long bizId, String bizNo,
                        Map<String, Object> payload, String dedupeKey) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (Exception e) {
            throw new IllegalStateException("异步事件载荷序列化失败: " + eventCode, e);
        }
        try {
            jdbc.update("INSERT INTO sys_event_outbox "
                            + "(event_code,biz_type,biz_id,biz_no,payload,dedupe_key,status,retry_count,max_retry,next_retry_time) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,NOW())",
                    eventCode, bizType, bizId, bizNo, json, dedupeKey,
                    AsyncEventStatusEnum.PENDING.getValue(), 0, MAX_RETRY);
        } catch (DuplicateKeyException e) {
            log.info("异步事件待处理记录已存在，合并: eventCode={}, dedupeKey={}", eventCode, dedupeKey);
        }
    }

    /** 全局缺料只标脏，由定时任务合并重算。 */
    public void markGlobalShortageDirty() {
        enqueue(SHORTAGE_GLOBAL_DIRTY, "global", null, "全部订单",
                Map.of("bizType", "global", "bizNo", "全部订单"), SHORTAGE_GLOBAL_DIRTY);
    }

    public List<Long> findDueIds(int limit) {
        return jdbc.queryForList("SELECT id FROM sys_event_outbox "
                        + "WHERE status=? AND event_code<>? "
                        + "AND (next_retry_time IS NULL OR next_retry_time<=NOW()) ORDER BY id LIMIT ?",
                Long.class, AsyncEventStatusEnum.PENDING.getValue(), SHORTAGE_GLOBAL_DIRTY, limit);
    }

    public List<Long> findDueIds(String eventCode, int limit) {
        return jdbc.queryForList("SELECT id FROM sys_event_outbox "
                        + "WHERE status=? AND event_code=? "
                        + "AND (next_retry_time IS NULL OR next_retry_time<=NOW()) ORDER BY id LIMIT ?",
                Long.class, AsyncEventStatusEnum.PENDING.getValue(), eventCode, limit);
    }

    /** CAS 抢占一条待处理事件；返回 false 表示已被其他 worker 取走。 */
    public boolean claim(long id) {
        int rows = jdbc.update("UPDATE sys_event_outbox SET status=?, lock_time=NOW(), update_time=NOW() "
                        + "WHERE id=? AND status=? AND (next_retry_time IS NULL OR next_retry_time<=NOW())",
                AsyncEventStatusEnum.PROCESSING.getValue(), id, AsyncEventStatusEnum.PENDING.getValue());
        return rows == 1;
    }

    /** 处理中超时的事件自动回收：重试次数用尽则置失败。 */
    public void recoverStale() {
        jdbc.update("UPDATE sys_event_outbox SET "
                        + "status=CASE WHEN retry_count + 1 >= max_retry THEN ? ELSE ? END, "
                        + "finished_time=CASE WHEN retry_count + 1 >= max_retry THEN NOW() ELSE NULL END, "
                        + "next_retry_time=CASE WHEN retry_count + 1 >= max_retry THEN NULL ELSE NOW() END, "
                        + "retry_count=retry_count+1, lock_time=NULL, "
                        + "last_error=COALESCE(last_error,'处理超时，自动重试'), update_time=NOW() "
                        + "WHERE status=? AND lock_time < DATE_SUB(NOW(), INTERVAL 10 MINUTE)",
                AsyncEventStatusEnum.FAILED.getValue(), AsyncEventStatusEnum.PENDING.getValue(),
                AsyncEventStatusEnum.PROCESSING.getValue());
    }

    public OutboxEvent load(long id) {
        List<OutboxEvent> rows = jdbc.query(
                "SELECT id,event_code,biz_type,biz_id,biz_no,payload,dedupe_key,retry_count,max_retry "
                        + "FROM sys_event_outbox WHERE id=?",
                (rs, rowNum) -> new OutboxEvent(
                        rs.getLong("id"),
                        rs.getString("event_code"),
                        rs.getString("biz_type"),
                        rs.getObject("biz_id") == null ? null : rs.getLong("biz_id"),
                        rs.getString("biz_no"),
                        rs.getString("payload"),
                        rs.getString("dedupe_key"),
                        rs.getInt("retry_count"),
                        rs.getInt("max_retry")),
                id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void markSuccess(long id) {
        jdbc.update("UPDATE sys_event_outbox SET status=?, lock_time=NULL, finished_time=NOW(), "
                        + "next_retry_time=NULL, last_error=NULL, update_time=NOW() WHERE id=? AND status=?",
                AsyncEventStatusEnum.SUCCESS.getValue(), id, AsyncEventStatusEnum.PROCESSING.getValue());
    }

    public void markRetry(long id, String error) {
        String text = error == null || error.isBlank() ? "异步事件处理失败" : error;
        if (text.length() > 500) {
            text = text.substring(0, 500);
        }
        jdbc.update("UPDATE sys_event_outbox SET "
                        + "status=CASE WHEN retry_count + 1 >= max_retry THEN ? ELSE ? END, "
                        + "finished_time=CASE WHEN retry_count + 1 >= max_retry THEN NOW() ELSE NULL END, "
                        + "next_retry_time=CASE WHEN retry_count + 1 >= max_retry THEN NULL ELSE DATE_ADD(NOW(), INTERVAL 30 SECOND) END, "
                        + "retry_count=retry_count+1, lock_time=NULL, last_error=?, update_time=NOW() "
                        + "WHERE id=? AND status=?",
                AsyncEventStatusEnum.FAILED.getValue(), AsyncEventStatusEnum.PENDING.getValue(),
                text, id, AsyncEventStatusEnum.PROCESSING.getValue());
    }

    /** 人工重试某订单的失败事件；只重置失败项，不动处理中/成功项。 */
    public int retryFailedForOrder(long orderId) {
        return jdbc.update("UPDATE sys_event_outbox SET status=?, next_retry_time=NOW(), lock_time=NULL, "
                        + "retry_count=0, finished_time=NULL, update_time=NOW() "
                        + "WHERE biz_type='order' AND biz_id=? AND status=?",
                AsyncEventStatusEnum.PENDING.getValue(), orderId, AsyncEventStatusEnum.FAILED.getValue());
    }

    /** 订单交接/详情页展示的后处理状态，不含内部 dirty 标记。 */
    public List<Map<String, Object>> listByOrder(long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id,event_code,status,retry_count,max_retry,last_error,create_time,finished_time "
                        + "FROM sys_event_outbox WHERE biz_type='order' AND biz_id=? "
                        + "ORDER BY id DESC LIMIT 30", orderId);
        return rows.stream().map(row -> {
            int status = ((Number) row.get("status")).intValue();
            String eventCode = String.valueOf(row.get("event_code"));
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", ((Number) row.get("id")).longValue());
            view.put("eventCode", eventCode);
            view.put("eventName", eventName(eventCode));
            view.put("status", status);
            view.put("statusLabel", AsyncEventStatusEnum.getByValue(status).getLabel());
            view.put("retryCount", row.get("retry_count"));
            view.put("maxRetry", row.get("max_retry"));
            view.put("lastError", row.get("last_error"));
            view.put("failed", status == AsyncEventStatusEnum.FAILED.getValue());
            view.put("createTime", formatTime(row.get("create_time")));
            view.put("finishedTime", formatTime(row.get("finished_time")));
            return view;
        }).toList();
    }

    private static String eventName(String eventCode) {
        return switch (eventCode) {
            case ORDER_APPROVED -> "审核通过通知";
            case ORDER_CONFIRMED -> "客户回签通知";
            case ORDER_SHORTAGE_RECHECK -> "本单齐套检查";
            case ORDER_SAMPLE_CREATE -> "生成样品单";
            case ORDER_WORKITEM_DISPATCH -> "派发工程任务";
            case ORDER_STOCK_RESERVE -> "成品库存预留";
            default -> eventCode;
        };
    }

    private static String formatTime(Object value) {
        if (value == null) return null;
        LocalDateTime time = value instanceof Timestamp ts ? ts.toLocalDateTime()
                : value instanceof LocalDateTime ldt ? ldt : null;
        return time == null ? String.valueOf(value) : time.format(TIME_FORMAT);
    }

    public record OutboxEvent(long id, String eventCode, String bizType, Long bizId, String bizNo,
                              String payload, String dedupeKey, int retryCount, int maxRetry) {
    }
}
