package com.jjx.production.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 多层净需求只读试算结果（dev-20261111-006）。 */
@Data
@Schema(description = "多层净需求只读试算结果")
public class RequirementSummaryVO {

    private Boolean readOnly = Boolean.TRUE;
    private Boolean stockWritten = Boolean.FALSE;
    private Boolean confirmSupported = Boolean.FALSE;
    private String note;
    private String previewToken;
    private java.util.Map<Long,String> bomFingerprints = new java.util.LinkedHashMap<>();

    private Long productId;
    private String productCode;
    private String productName;
    private String productUnit;
    private Long bomId;
    private String bomCode;
    private BigDecimal requestedQuantity;
    private ProductRequirementVO productRequirement;
    private LocalDate demandDate;
    private Long warehouseId;
    private LocalDateTime generatedAt;

    /** 全表草稿/待审批采购数量合计：未批准，只展示、不抵扣缺口。 */
    private BigDecimal plannedPurchaseSupply;

    private List<RequirementNodeVO> nodes = new ArrayList<>();
    private List<RequirementLineVO> lines = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    /** 半成品库存消耗明细；每个半成品只抵扣它包含的项目，不要求凑齐整套。 */
    private List<SemiCoverageRowVO> semiCoverage = new ArrayList<>();
    /** 按项目分别抵扣结果；某项目覆盖为0不影响其他项目。 */
    private List<SemiProjectCoverageVO> semiProjectCoverage = new ArrayList<>();
    private BigDecimal semiDemandQuantity;
    /** 兼容旧展示：各项目覆盖台数的最小值；不再作为物料净需求展开口径。 */
    private BigDecimal semiCoveredQuantity;
}
