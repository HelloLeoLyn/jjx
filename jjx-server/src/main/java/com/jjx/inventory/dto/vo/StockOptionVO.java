package com.jjx.inventory.dto.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 库存物品只读选择项：用于表单选择器，不返回成本、安全库存等管理数据。 */
@Data
public class StockOptionVO {
    private Long inventoryItemId;
    private String itemType;
    private Long sourceId;
    private Long materialId;
    private String materialCode;
    private String materialName;
    private String specification;
    private String unit;
    private BigDecimal availableQuantity;
}
