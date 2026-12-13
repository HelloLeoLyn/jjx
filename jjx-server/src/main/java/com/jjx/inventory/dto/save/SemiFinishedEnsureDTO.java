package com.jjx.inventory.dto.save;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.Data;

/** 半成品档案按需建档入参（dev-20261213-021）：机种 + 项目集合。 */
@Data
@Schema(description = "半成品档案按需建档入参")
public class SemiFinishedEnsureDTO {

    @NotNull(message = "机种不能为空")
    @Schema(description = "机种（产品）ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long productId;

    @NotEmpty(message = "至少选择一个项目")
    @Schema(description = "项目集合（标准工序 ID，多选；集合不同即不同半成品）",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Long> processIds;
}
