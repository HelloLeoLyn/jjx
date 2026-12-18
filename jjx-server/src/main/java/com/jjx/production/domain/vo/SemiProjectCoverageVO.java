package com.jjx.production.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/** 半成品按项目材料抵扣：每个BOM项目单独给出需求、覆盖与剩余数量。 */
@Data
@Schema(description = "半成品按项目的材料抵扣结果")
public class SemiProjectCoverageVO {

    private Long projectId;
    private String projectName;
    @Schema(description = "该项目的成品需求数量")
    private BigDecimal demandQty;
    @Schema(description = "该项目被半成品覆盖的台数")
    private BigDecimal semiCoveredQty;
    @Schema(description = "该项目抵扣后仍需生产的台数")
    private BigDecimal remainingQty;
}
