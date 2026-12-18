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

    /** 半成品（机种+项目集合）库存抵扣结果；多个半成品可按项目集合组合覆盖成品，覆盖完整才抵扣。 */
    private List<SemiCoverageRowVO> semiCoverage = new ArrayList<>();
    /** 半成品需求基准（新增生产量）、组合覆盖的成品数量；半成品消耗件数见 semiCoverage 各行 allocatedQty。 */
    private BigDecimal semiDemandQuantity;
    private BigDecimal semiCoveredQuantity;
}
