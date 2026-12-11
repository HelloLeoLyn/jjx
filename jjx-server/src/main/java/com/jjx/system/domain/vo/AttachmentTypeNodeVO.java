package com.jjx.system.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 附件类型树节点：任意层级递归带 children（一级 → 二级 → 三级…），叶子 children 为空。 */
@Schema(description = "附件类型树节点")
public record AttachmentTypeNodeVO(
        @Schema(description = "类型ID") Long typeId,
        @Schema(description = "编码") String code,
        @Schema(description = "名称") String name,
        @Schema(description = "上级类型编码；一级分类为 null") String parentCode,
        @Schema(description = "是否从上传类型下拉中隐藏") boolean hidden,
        @Schema(description = "是否启用") Integer isActive,
        @Schema(description = "排序") Integer sortOrder,
        @Schema(description = "图片大类") String categoryName,
        @Schema(description = "子图类型") String subTypeName,
        @Schema(description = "可用来源编码") List<String> sources,
        @Schema(description = "下级类型（任意层级）") List<AttachmentTypeNodeVO> children) {
}
