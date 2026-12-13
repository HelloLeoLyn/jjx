package com.jjx.engineering.workitem;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 工程工作项（dev-20261213-002）：任务只是需求/派工层，作业规范版本仍是唯一交付物。
 * <p>SPEC_PREP 是产品级规范准备任务，DRAWING 仍按订单明细派发；demand 记录触发任务的订单明细。</p>
 */
public final class EngineeringWorkItem {
    private EngineeringWorkItem() {}

    public enum Type {
        SPEC_PREP("规范准备"),
        DRAWING("工程出图");

        private final String label;

        Type(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** PENDING 待处理；DONE 已完成；INVALID 已失效/已取消。 */
    public enum Status {
        PENDING("待处理"),
        DONE("已完成"),
        INVALID("已失效");

        private final String label;

        Status(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum DemandStatus {
        PENDING("待复评"),
        CLOSED("已关闭");

        private final String label;

        DemandStatus(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** 任务持久化字段；需求事实在 demand 行，任务不复制规范内容。 */
    public record Task(long id, Type type, Status status, long productId, Long orderId, Long orderItemId,
                       String groupKey, Long assigneeId, String assigneeName, String assignedBy,
                       LocalDateTime assignedTime, String priority, LocalDate expectDate,
                       Long specVersionId, Long confirmationRecordId, String basisHash,
                       String customerVersion, String changeDescription, Long historyRecordId,
                       Long attachmentId, int urgeCount, LocalDateTime lastUrgeTime,
                       int retryCount, String lastError, LocalDateTime lastRetryTime,
                       String closeReason, Long reopenFromId, String completeBy, LocalDateTime completeTime,
                       String createBy, LocalDateTime createTime, Long legacyTaskId) {}

    /** 需求行：一条订单明细对任务的诉求，关闭时保留复评结果，不覆盖历史。 */
    public record Demand(long id, long workItemId, long orderId, long orderItemId,
                         Long confirmationRecordId, Long specVersionId, String basisHash,
                         String customerVersion, String changeDescription, LocalDate expectDate,
                         DemandStatus status, String reassessResult, String closeReason,
                         String createBy, LocalDateTime createTime) {}

    public record DemandView(long id, long orderId, String orderNo, long orderItemId,
                             String productCode, String productName, Long confirmationRecordId,
                             Long specVersionId, String specVersionNo, String customerVersion,
                             String changeDescription, LocalDate expectDate, DemandStatus status,
                             String reassessResult, String closeReason, LocalDateTime createTime) {}

    /** 列表/详情读模型；demandCount 与 demands 由读模型批量装配。 */
    public record View(long id, Type type, Status status, long productId, String productCode,
                       String productName, Long orderId, String orderNo, Long orderItemId,
                       String groupKey, Long assigneeId, String assigneeName, String priority,
                       LocalDate expectDate, Long specVersionId, String specVersionNo,
                       Long attachmentId, int urgeCount, LocalDateTime lastUrgeTime,
                       String closeReason, Long reopenFromId, String completeBy,
                       LocalDateTime completeTime, String createBy, LocalDateTime createTime,
                       boolean overdue, int demandCount, List<DemandView> demands) {}
}
