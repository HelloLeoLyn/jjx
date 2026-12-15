package com.jjx.sales.handover;

import com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO;
import com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 审核通过后按交接勾选自动创建关联样品单（dev-20261213-003）。
 * 在审核事务提交后调用；单个独立事务创建，失败不回滚审核，写 need_sample=-1 + 失败原因，可重试。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderHandoverSampleService {
    private final JdbcTemplate jdbc;
    private final ISampleOrderService sampleOrders;
    private final OrderHandoverSampleCreateTx createTx;

    /** afterCommit 调用；只处理 need_sample=1。 */
    public void createPending(long orderId) {
        run(orderId, 1, false);
    }

    /** 失败重试：只处理 need_sample=-1。 */
    public void retryFailed(long orderId) {
        run(orderId, -1, false);
    }

    /**
     * 异步 worker 调用：先处理待生成，再重试历史失败项；失败原因已独立落库后抛出，
     * 由 outbox 重试；重复执行由来源明细唯一键和已有样品单检查兜底，不重复建单。
     */
    public void processForOutbox(long orderId) {
        processForOutbox(orderId, null);
    }

    /** 异步 worker 调用：带事件触发人；线程内设置操作人供审计字段兜底，结束后恢复。 */
    public void processForOutbox(long orderId, String operator) {
        String previous = SecurityUtils.getAsyncActor();
        boolean override = operator != null && !operator.isBlank();
        if (override) SecurityUtils.setAsyncActor(operator);
        try {
            run(orderId, 1, true);
            run(orderId, -1, true);
        } finally {
            if (override) {
                if (previous == null || previous.isBlank()) SecurityUtils.clearAsyncActor();
                else SecurityUtils.setAsyncActor(previous);
            }
        }
    }

    private void run(long orderId, int flag, boolean rethrow) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id AS itemId FROM sales_order_product WHERE order_id=? AND need_sample=? ORDER BY id",
                orderId, flag);
        if (rows.isEmpty()) return;
        List<Long> ids = rows.stream().map(r -> ((Number) r.get("itemId")).longValue()).toList();
        try {
            SalesOrderSampleOptionsVO options = sampleOrders.getSalesOrderSampleOptions(orderId);
            if (options == null || options.getSourceVersion() == null)
                throw new IllegalStateException("来源订单打样资料不可用");
            List<Long> pending = new ArrayList<>();
            for (SalesOrderSampleOptionsVO.Item item : options.getItems() == null ? List.<SalesOrderSampleOptionsVO.Item>of() : options.getItems()) {
                if (!ids.contains(item.getItemId())) continue;
                boolean active = item.getActiveSamples() != null && !item.getActiveSamples().isEmpty();
                if (active) {
                    markCreated(item.getItemId());
                } else {
                    pending.add(item.getItemId());
                }
            }
            if (pending.isEmpty()) {
                jdbc.update("UPDATE sales_order SET sample_create_error=NULL WHERE order_id=?", orderId);
                return;
            }
            SalesOrderBatchSampleDTO dto = new SalesOrderBatchSampleDTO();
            dto.setSourceVersion(options.getSourceVersion());
            List<SalesOrderBatchSampleDTO.Item> items = new ArrayList<>();
            for (Long id : pending) {
                var item = new SalesOrderBatchSampleDTO.Item();
                item.setItemId(id);
                item.setQuantity(BigDecimal.ONE);
                items.add(item);
            }
            dto.setItems(items);
            createTx.create(orderId, dto);
            for (Long id : pending) markCreated(id);
            jdbc.update("UPDATE sales_order SET sample_create_error=NULL WHERE order_id=?", orderId);
        } catch (Exception e) {
            String message = e.getMessage() == null ? "打样单生成失败" : e.getMessage();
            if (message.length() > 480) message = message.substring(0, 480);
            for (Long id : ids) {
                jdbc.update("UPDATE sales_order_product SET need_sample=-1 WHERE id=?", id);
            }
            jdbc.update("UPDATE sales_order SET sample_create_error=? WHERE order_id=?", message, orderId);
            log.error("审核通过后生成样品单失败（不回滚审核，可重试）order={}: {}", orderId, message, e);
            if (rethrow) {
                if (e instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException(message, e);
            }
        }
    }

    private void markCreated(long itemId) {
        jdbc.update("UPDATE sales_order_product SET need_sample=2 WHERE id=?", itemId);
    }
}
