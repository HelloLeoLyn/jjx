package com.jjx.inventory.domain;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.jjx.common.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 仓库表实体类
 * 对应表：inventory_warehouse
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inventory_warehouse")
public class InventoryWarehouse extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 仓库ID */
    @TableId(type = IdType.AUTO)
    private Long warehouseId;

    /** 仓库编码 */
    private String warehouseCode;

    /** 仓库名称 */
    private String warehouseName;

    /** 仓库类型：normal普通/quality质检/finished成品/scrap废品/raw原料/semi半成品/tool刀模·菲林·网版 */
    private String warehouseType;

    /** 库位编码用途前缀（2026-12-13 dev-20261213-016）：F成品/R原料/K油墨/S半成品/D刀模/M菲林/W网版 */
    private String codePrefix;

    /** 仓库位置描述 */
    private String location;

    /** 仓库负责人 */
    private String manager;

    /** 联系电话 */
    private String contactPhone;

    /** 排序序号 */
    private Integer sortOrder;

    /** 状态：0正常 1停用 */
    private String status;

}
