package com.jjx.system.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

/** 附件类型新增/修改入参；parentCode 为空表示一级分类。 */
@Data
@Schema(description = "附件类型保存入参")
public class AttachmentTypeDTO {
    @Schema(description = "类型ID（修改时必填）")
    private Long typeId;

    @Schema(description = "上级分类编码；空=一级分类")
    private String parentCode;

    @NotBlank(message = "编码不能为空")
    @Schema(description = "编码（创建后不可改）")
    private String code;

    @NotBlank(message = "名称不能为空")
    @Schema(description = "名称")
    private String name;

    @Schema(description = "排序")
    private Integer sortOrder;

    @Schema(description = "是否启用：1/0")
    private Integer isActive;

    @Schema(description = "是否从上传类型下拉中隐藏（仅二级类型）")
    private Boolean hidden;

    @Schema(description = "可用来源编码（仅二级类型，至少一个）")
    private List<String> sources;
}
