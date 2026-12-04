package com.jjx.system.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 附件类型树节点：一级分类带 children，二级类型 children 为空。 */
@Schema(description = "附件类型树节点")
public record AttachmentTypeNodeVO(
        @Schema(description = "类型ID") Long typeId,
        @Schema(description = "编码") String code,
        @Schema(description = "名称") String name,
        @Schema(description = "上级分类编码；一级分类为 null") String parentCode,
        @Schema(description = "是否从上传类型下拉中隐藏") boolean hidden,
        @Schema(description = "是否启用") Integer isActive,
        @Schema(description = "排序") Integer sortOrder,
        @Schema(description = "可用来源编码") List<String> sources,
        @Schema(description = "下级类型") List<AttachmentTypeNodeVO> children) {
}
