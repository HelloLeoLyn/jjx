package com.jjx.inventory.dto.query;

import com.jjx.common.core.page.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;


/**
 * 物料查询参数DTO
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MaterialQueryDTO extends PageQuery{

    private Long materialId;

    private String keyword;
    /** 加工终端精确匹配，必须在数据库分页前过滤。 */
    private java.math.BigDecimal processingWidthMm;
    private java.math.BigDecimal processingLengthMm;
    private String processingUnit;

    private String materialCode;

    private String materialName;

    /** 分类根筛选R/S/F；不对应主表列。 */
    private String rootType;


    /**
     * @deprecated 单值标签筛选，已由 tagIds + tagMatchMode 取代（dev-20260912-007）
     */
    @Deprecated
    private Long tagId;

    /** 标签ID集合（多选，与 tagMatchMode 配合，dev-20260912-007） */
    private java.util.List<Long> tagIds;

    /** 标签匹配模式：AND=同时含全部（默认）；OR=含任一 */
    private String tagMatchMode;

    private Long categoryId;

    /** unclassified / rule_unconfirmed / confirmed */
    private String classStatus;

    private String specification;
    private String materialGrade;
    private String materialMeta;
    /** 仅库存物料管理列表：排除油墨物料（material_meta 为空或非 INK）；默认空不改变其他调用方。 */
    private Boolean excludeInk;
    private String materialForm;
    private Boolean masterDataOnly;
    private Boolean isCustomerSupplied;
    private Boolean isSample;
    private String model;
    private String color;
    private String brand;

    /** 属性筛选：JSON 数组 [{"key":"component_type","value":"LED"}]，多条件 AND（dev-20261030-019）。 */
    private String attributeFilters;


    private String status;

    private Boolean batchControl;

    private Long supplierId;

    private Long defaultWarehouseId;

    /** 仅查默认仓库为空的档案（半成品待完善清单，dev-20261213-032）。 */
    private Boolean defaultWarehouseMissing;

    private Boolean lowStock;

    private Boolean expiring;

    private String createTimeStart;

    private String createTimeEnd;

    private String orderBy;

    private String orderDirection;
}
