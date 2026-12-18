package com.jjx.production.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 工单用料计算三层方案：成品库存 -> 机种+项目集合半成品 -> 物料/原料。 */
@Data
public class MaterialPlanView {
    private String sourceType;
    private Long sourceId;
    private Long itemId;
    private String sourceKey;
    private String sourceNo;
    private String sourceStatus;
    private String customerName;
    private String parentSourceNo;
    private String remark;

    private Long productId;
    private String productCode;
    private String productName;
    private String productUnit;
    private BigDecimal sourceQuantity;
    private Long bomId;
    private String bomCode;
    private String bomVersion;
    private Long workSpecVersionId;
    private String workSpecVersionNo;

    private LocalDate demandDate;
    private Long warehouseId;
    private String warehouseName;

    /** 后端下发的默认消耗顺序，前端不得硬编码。 */
    private List<String> consumptionOrder = new ArrayList<>(List.of("FINISHED", "SEMI", "MATERIAL"));
    private BigDecimal requestedQuantity;
    private BigDecimal finishedConsume;
    private BigDecimal remainingProductionQuantity;

    /** 成品库存层：需求、可用库存、建议消耗。 */
    private ProductRequirementVO finished;
    /** 机种+项目组合半成品层：候选组合、建议抵扣、缺口。 */
    private List<SemiCoverageRowVO> semiCoverage = new ArrayList<>();
    private BigDecimal semiDemandQuantity;
    private BigDecimal semiCoveredQuantity;
    private Map<Long, BigDecimal> semiConsume;
    /** 物料/原料层净需求汇总。 */
    private List<RequirementLineVO> materialLines = new ArrayList<>();
    /** 物料层可分配行（BOM/制造BOM/替代料），沿用现有领料预览结构。 */
    private List<Map<String, Object>> materialRows = new ArrayList<>();

    private List<String> warnings = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();
    private String previewToken;

    private Long savedPlanId;
    private Boolean savedReserve;
    private LocalDateTime savedAt;
}
