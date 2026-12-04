package com.jjx.system.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 附件类型平铺视图：一级分类 parentCode 为空；来源与隐藏都是显式字段。 */
@Schema(description = "附件类型")
public record AttachmentTypeVO(
        @Schema(description = "类型ID") Long typeId,
        @Schema(description = "编码") String code,
        @Schema(description = "名称") String name,
        @Schema(description = "上级分类编码；一级分类为 null") String parentCode,
        @Schema(description = "上级分类名称") String parentName,
        @Schema(description = "是否从上传类型下拉中隐藏") boolean hidden,
        @Schema(description = "是否启用") Integer isActive,
        @Schema(description = "排序") Integer sortOrder,
        @Schema(description = "可用来源编码") List<String> sources) {
}
