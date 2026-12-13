package com.jjx.inventory.dto.save;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import lombok.Data;

/** 半成品入库入参（dev-20261213-025）：来源工单 + 项目集合 + 数量。 */
@Data
@Schema(description = "半成品入库入参")
public class SemiInboundCreateDTO {

    @NotNull(message = "工单不能为空")
    @Schema(description = "来源工单ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long orderId;

    @NotEmpty(message = "至少选择一个项目")
    @Schema(description = "项目集合（标准工序 ID，多选；勾选结果即半成品）",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Long> processIds;

    @NotNull(message = "入库数量不能为空")
    @DecimalMin(value = "0", inclusive = false, message = "入库数量必须大于 0")
    @Schema(description = "入库数量（不校验工单累计合格上限）", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal quantity;

    @Schema(description = "备注（如停工原因）")
    private String remark;
}
