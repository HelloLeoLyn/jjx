package com.jjx.production.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 工单用料计算统一方案请求：来源决定产品/BOM，服务端读取库存与供给。 */
@Data
public class MaterialPlanRequest {
    /** salesOrder / workOrder / productionPlan（大小写、下划线兼容）。 */
    private String sourceType;
    private Long sourceId;
    /** 仅生产计划预览使用：本次拆分下达合计，服务端校验动态剩余额度。 */
    private BigDecimal requestedQuantity;
    /** 销售订单产品行；单行订单可空。 */
    private Long itemId;
    private LocalDate demandDate;
    private Long warehouseId;
    /** 操作员调整成品本次消耗量；空按默认。 */
    private BigDecimal finishedConsume;
    /** 操作员调整半成品组合抵扣量（materialId -> 数量）；空按默认。 */
    private Map<Long, BigDecimal> semiConsume;
    /** 操作员调整的物料/替代料本次领料量；空按默认行。 */
    private List<MaterialPlanLine> materials;
    /** 默认 false；true 才预占库存。 */
    private Boolean reserve;
    /** 预览返回的方案凭证；保存时用于检测库存/供给或工程基准变化。 */
    private String previewToken;

    @Data
    public static class MaterialPlanLine {
        private Long materialId;
        private BigDecimal quantity;
    }
}
