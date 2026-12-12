package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** 确认子流程协议。主订单状态不参与此状态机；记录按订单明细而非产品唯一。 */
public final class OrderConfirmation {
    private OrderConfirmation() {}
    public enum Conclusion { REUSE_HISTORY, NEW_DRAWING, NO_CONFIRMATION }
    public enum Stage { DECIDED, IMAGE_READY, CUSTOMER_CONFIRMED }
    public enum Suggestion { FIRST_CONFIRMATION, ENGINEERING_CHANGED, REUSABLE, MANUAL_REVIEW }
    public enum Flow { UNDECIDED, WAITING_DRAWING, WAITING_APPROVAL, READY, CUSTOMER_CONFIRMED }
    public record Declaration(String customerVersion, String changeDescription) {}
    public record Decision(Conclusion conclusion, String customerVersion, String changeDescription,
                           Long historyId, String reason, Long expectedRecordId) {}
    public record Basis(long orderId, long itemId, long customerId, long productId,
                        Long specVersionId, String fingerprint, JsonNode engineering,
                        String customerVersion, String changeDescription) {}
    public record Assessment(Basis basis, Suggestion suggestion, List<Long> historyIds,
                             List<String> reasons) {}
    public record Record(long id, Basis basis, Conclusion conclusion, Stage stage,
                         Long historyId, JsonNode image, String reason, String operator,
                         String approver, String approvalReason, String operatedAt) {
        public Record(long id, Basis basis, Conclusion conclusion, Stage stage,
                      Long historyId, JsonNode image, String reason, String operator,
                      String approver, String approvalReason) {
            this(id,basis,conclusion,stage,historyId,image,reason,operator,approver,approvalReason,
                    java.time.LocalDateTime.now().toString());
        }
    }
    public record Line(long itemId, String productCode, String productName,
                       Assessment assessment, Record record, Flow flow) {}
    public record Summary(long orderId, Flow flow, List<Line> lines) {}
    /** 提交审核前逐明细建议：blocked 为关键字段不全，不能提交。 */
    public record SubmitLine(long itemId, String productCode, String productName,
                             Suggestion suggestion, List<String> reasons, boolean blocked) {}
    public record SubmitCheck(boolean canSubmit, List<String> blockers, List<SubmitLine> items) {}
}
