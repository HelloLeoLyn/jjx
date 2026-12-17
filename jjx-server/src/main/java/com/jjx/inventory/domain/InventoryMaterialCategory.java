package com.jjx.inventory.domain;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.jjx.common.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 物料分类实体类
 * 对应表：inventory_material_category
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inventory_material_category")
public class InventoryMaterialCategory extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 分类ID */
    @TableId(type = IdType.AUTO)
    private Long categoryId;

    /** 分类编码 */
    private String categoryCode;
    /** 型号前缀，无启用子类的叶子保存时必填（1～8位大写字母或数字）；父级可空，非空须唯一。 */
    private String modelPrefix;

    /** 颜色允许多选：0 否 / 1 是（dev-20261217-012）。 */
    private String colorMulti;

    /** 分类名称 */
    private String categoryName;

    /** 父分类ID，0表示顶级分类 */
    private Long parentId;


    /** 层级：1一级/2二级/3三级/4四级 */
    private Integer categoryLevel;

    /** 分类路径（编码），如：RAW/RAW_AUX/RAW_AUX_PROTECT */
    private String categoryPath;

    /** 中文全路径，如：原材料/辅材/保护膜（dev-20261024-006，搜索与展示用） */
    private String namePath;

    /** 排序序号 */
    private Integer sortOrder;

    /** 状态：0正常 1停用 */
    private String status;

}
