package com.jjx.sales.drawing;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 工程出图任务（dev-20261212-016）：订单明细级、只对应一次确认事实版本。
 * 任务只承载「该明细按当前工程基准需要新出图」这件事，确认图本身仍由
 * sales_order_confirmation 记录引用附件，本类不存第二份齐套状态。
 */
public final class OrderDrawingTask {
    private OrderDrawingTask() {}

    /** PENDING 待出图；DONE 已出图；WITHDRAWN 已撤回；INVALID 已失效（基准变化/结论更新/订单取消）。 */
    public enum Status {
        PENDING("待出图"),
        DONE("已出图"),
        WITHDRAWN("已撤回"),
        INVALID("已失效");

        private final String label;

        Status(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** 任务持久化字段；展示字段由读模型补全。 */
    public record Task(long id, long orderId, long orderItemId, long customerId, long productId,
                       long specVersionId, long confirmationRecordId, String basisHash,
                       String customerVersion, String changeDescription, Long historyRecordId,
                       LocalDate expectDate, Status status, Long attachmentId, int urgeCount,
                       LocalDateTime lastUrgeTime, String closeReason, Long reopenFromTaskId,
                       String completeBy, LocalDateTime completeTime, String createBy,
                       LocalDateTime createTime) {}

    /** 读模型：列表/详情一次带出订单号、产品与作业规范版本号，不暴露第二个写入来源。 */
    public record View(long id, long orderId, long orderItemId, String orderNo, long productId,
                       String productCode, String productName, long specVersionId, String specVersionNo,
                       long confirmationRecordId, String customerVersion, String changeDescription,
                       Long historyRecordId, String historyLabel, LocalDate expectDate, Status status,
                       Long attachmentId, int urgeCount, LocalDateTime lastUrgeTime, String closeReason,
                       Long reopenFromTaskId, String completeBy, LocalDateTime completeTime,
                       String createBy, LocalDateTime createTime) {}

}
