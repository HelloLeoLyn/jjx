package com.jjx.sales.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 订单产品明细实体类
 * 销售订单与产品的关联表，记录订单中的产品明细信息
 */
@Data
@TableName("sales_order_product")
public class SalesOrderProduct{
    /**
     * 主键ID
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 产品数量
     */
    private Integer quantity;

    /**
     * 产品金额
     */
    private BigDecimal amount;

    /**
     * 订单ID
     */
    private Long orderId;

    /**
     * 产品ID
     */
    private Long productId;

    /** 作业规范发布版本ID；历史空值不推断。 */
    private Long workSpecVersionId;

    /** 交接页打样需求：0不需要/1需打样/2已生成样品单/-1生成失败待重试。 */
    private Integer needSample;

    /** 交接确认选择的工程承接人；空表示按责任矩阵派发。 */
    private Long engineerId;
    private String engineerName;

    /**
     * 单位
     */
    private String unit;

    /**
     * 单价
     */
    private BigDecimal unitPrice;

    /**
     * 产品编码
     */
    private String productCode;

    /**
     * 产品名称
     */
    private String productName;

    /**
     * 备注
     */
    private String remark;

    /**
     * 规格描述
     */
    private String specification;

    /**
     * 客户物料号
     */
    private String customerMaterialNo;

    /** 销售申报的客户确认版本（草稿字段，不是确认事实；dev-20261212-015）。 */
    private String customerVersion;

    /** 销售申报的变化说明；非空视为显式工程变化，禁止自动沿用历史（dev-20261212-015）。 */
    private String changeDescription;

    /**
     * 行备注
     */
    private String lineRemark;

    /** 订单保存时的产品行交期快照；历史空值不推断。 */
    private Integer deliveryDays;
    private java.time.LocalDate estimatedDeliveryDate;

}
