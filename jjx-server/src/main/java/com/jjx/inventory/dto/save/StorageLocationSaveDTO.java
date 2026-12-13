package com.jjx.inventory.dto.save;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 库位新增参数DTO
 * 2026-12-13（dev-20261213-016）：名称与编码由区/架/层/格段生成，临时位走 tempName；
 * locationName/locationCode 仅为兼容直连接口保留，必须与段生成结果一致，否则拒绝。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StorageLocationSaveDTO {
    private Long warehouseId;
    private Long parentId;
    /** 区：A-Z 必填 */
    private String areaCode;
    /** 架：两位数字，可空 */
    private String shelfCode;
    /** 层：两位数字，可空（须先有架） */
    private String levelCode;
    /** 格：两位数字，可空（须先有层） */
    private String positionCode;
    /** 临时位名称（locationType=temp 时使用，≤20字且不含 |） */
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
