package com.jjx.inventory.dto.update;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 库位更新参数DTO
 * 2026-12-13（dev-20261213-016）：标准节点名称/编码仍由段生成；已有非标名称只在编辑其他属性时承接。
 */
@Data
public class StorageLocationUpdateDTO {

    private Long locationId;
    private Long warehouseId;
    private Long parentId;
    private String areaCode;
    private String shelfCode;
    private String levelCode;
    private String positionCode;
    private String tempName;
    private Boolean capacityEnabled;
    private String capacityUnit;
    private String remark;
    private String locationCode;
    private String locationName;
    private String locationType;
    private BigDecimal capacity;
    private BigDecimal width;
    private BigDecimal height;
    private BigDecimal depth;
    private Integer sortOrder;
    private String status;
}
