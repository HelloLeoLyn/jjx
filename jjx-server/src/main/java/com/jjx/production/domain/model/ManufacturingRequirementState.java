package com.jjx.production.domain.model;

import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 新需求聚合的持久记录；不保存库存余额。 */
public final class ManufacturingRequirementState {
    private ManufacturingRequirementState() {}
    @Data public static class Request {
        private Long id;
        private String requestNo;
        private String idempotencyKey;
        private String requestHash;
        private String previewHash;
        private Long productId;
        private Long bomId;
        private BigDecimal demandQty;
        private java.time.LocalDate demandDate;
        private Long warehouseId;
        private RequirementStatus status;
        private String inputSnapshot;
        private String resultSnapshot;
        private String reason;
        private String createBy;
        private String updateBy;
        private LocalDateTime createTime;
        private LocalDateTime updateTime;
    }
    @Data public static class Allocation {
        private Long id;
        private Long requirementId;
        private String nodeKey;
        private String itemType;
        private Long itemSourceId;
        private Long inventoryItemId;
        private SupplyType supplyType;
        private Long sourceId;
        private Long sourceOrderId;
        private Long warehouseId;
        private String unit;
        private BigDecimal sourceUnitFactor;
        private BigDecimal coveredQty;
        private BigDecimal occupiedQty;
        private BigDecimal consumedQty;
        private BigDecimal releasedQty;
        private Long parentAllocationId;
        private AllocationStatus status;
        private String reason;
        private String createBy;
        private String updateBy;
    }
    @Data public static class Execution {
        private Long id;
        private Long requirementId;
        private String nodeKey;
        private DocumentType documentType;
        private Long documentId;
        private String documentNo;
        private BigDecimal quantity;
        private String unit;
        private String actionKey;
        private String requestHash;
        private String createBy;
    }
}
