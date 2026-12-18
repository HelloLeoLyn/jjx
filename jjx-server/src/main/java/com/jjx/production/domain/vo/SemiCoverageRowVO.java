package com.jjx.production.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 半成品（机种+项目集合）库存消耗行：按项目材料逐项抵扣。 */
@Data
@Schema(description = "半成品（机种+项目集合）库存抵扣行")
public class SemiCoverageRowVO {

    private Long productId;
    private String productCode;
    private String productName;
    private Long materialId;
    private String materialCode;
    private String materialName;
    private String unit;
    @Schema(description = "项目集合（标准工序 ID，按 ID 升序）")
    private List<Long> projectIds = new ArrayList<>();
    private List<String> projectCodes = new ArrayList<>();
    private List<String> projectNames = new ArrayList<>();
    @Schema(description = "FULL=整组(项目集合等于BOM所需项目) / COMBO=组合 / SINGLE=单项目")
    private String kind;
    @Schema(description = "需求基准（新增生产量）")
    private BigDecimal demandQty;
    private BigDecimal stockAvailable;
    @Schema(description = "本次消耗的半成品数量；每件同时抵扣其包含的每个项目")
    private BigDecimal allocatedQty;
    @Schema(description = "兼容旧汇总：各项目覆盖台数最小值对应的剩余；不用于物料净需求")
    private BigDecimal gapQty;
    /** 可核对的库存批次候选（预占时复用同一库存批次身份）。 */
    private List<com.jjx.production.domain.vo.RequirementSupplyVO> supplies = new ArrayList<>();
}
