package com.jjx.inventory.domain;

import com.baomidou.mybatisplus.annotation.*;
import com.jjx.common.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 调拨单明细表实体类
 * 对应表：inventory_transfer_item
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inventory_transfer_item")
public class InventoryTransferItem extends BaseEntity {

    private static final long serialVersionUID = 1L;

    /** 审计字段：inventory_transfer_item 表无审计列，排除父类字段避免 INSERT 报 Unknown column */
    @TableField(exist = false)
    private String createBy;
    @TableField(exist = false)
    private java.time.LocalDateTime createTime;
    @TableField(exist = false)
    private String updateBy;
    @TableField(exist = false)
    private java.time.LocalDateTime updateTime;

    /** 明细ID */
    @TableId(type = IdType.AUTO)
    private Long itemId;

    /** 调拨单ID */
    private Long transferId;

    /** 用户明确选择的源库存行，旧单据为空时禁止猜测过账。 */
    private Long sourceStockItemId;

    /** 确认调出时冻结的来源和追溯信息，只由服务生成。 */
    private String outboundSnapshot;

    /** 统一库存物品ID */
    private Long inventoryItemId;

    /** 物料ID */
    private Long materialId;

    /** 物料编码（冗余） */
    private String materialCode;

    /** 物料名称（冗余） */
    private String materialName;

    /** 规格型号 */
    private String specification;

    /** 单位 */
    private String unit;

    /** 调拨数量 */
    private BigDecimal quantity;

    /** 单位成本 */
    private BigDecimal unitCost;

    /** 金额 */
    private BigDecimal amount;

    /** 批次号 */
    private String batchNo;

    /** 实际出库库位 */
    private Long fromLocationId;

    /** 实际入库库位 */
    private Long toLocationId;

    /** 已出库数量 */
    private BigDecimal outQuantity;

    /** 已入库数量 */
    private BigDecimal inQuantity;

    /** 状态：pending待处理/partial部分完成/completed已完成 */
    private Integer status;

}
