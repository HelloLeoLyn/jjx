package com.jjx.production.domain.vo;

import com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 可定位的供给来源；availableQty为同一库存基本单位，确认时重新锁定校核。 */
@Data
public class RequirementSupplyVO {
    private String itemType;
    private Long itemSourceId;
    private SupplyType type;
    private Long sourceId;
    private Long sourceOrderId;
    private String sourceNo;
    private Long inventoryItemId;
    private String warehouseName;
    private String locationName;
    private Long warehouseId;
    private Long locationId;
    private String batchNo;
    private String rollNo;
    private LocalDate availableDate;
    private String unit;
    private BigDecimal sourceUnitFactor;
    private BigDecimal onHand;
    private BigDecimal reserved;
    private BigDecimal availableQty;
}
