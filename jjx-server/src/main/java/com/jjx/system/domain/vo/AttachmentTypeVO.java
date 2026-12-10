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
        @Schema(description = "可用来源编码") List<String> sources,
        @Schema(description = "图片大类") String categoryName,
        @Schema(description = "子图类型") String subTypeName,
        @Schema(description = "必填判定分组号") Integer groupNo,
        @Schema(description = "REQUIRED/GROUP_ANY/OPTIONAL") String requiredLevel,
        @Schema(description = "同类型是否允许多张") Integer allowMulti,
        @Schema(description = "BLOCK/WARN/NONE") String dupPolicy,
        @Schema(description = "默认勾选打印") Integer defaultPrint,
        @Schema(description = "打印模块") String printModule,
        @Schema(description = "模块内位置") Integer printPosition,
        @Schema(description = "历史类型，不再新增") Integer legacy) {
}
