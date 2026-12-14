package com.jjx.sales.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 订单产品明细响应VO
 */
@Data
@Schema(description = "订单产品明细响应VO")
public class SalesOrderProductVO {

    @Schema(description = "主键ID", example = "1")
    private Long id;

    @Schema(description = "产品数量", example = "10")
    private Integer quantity;

    @Schema(description = "产品金额", example = "1000.00")
    private BigDecimal amount;

    @Schema(description = "订单ID", example = "1001")
    private Long orderId;

    @Schema(description = "产品ID", example = "2001")
    private Long productId;

    /** 作业规范发布版本ID；历史空值不推断。 */
    private Long workSpecVersionId;

    @Schema(description = "交接页打样需求：0不需要/1需打样/2已生成/-1失败待重试")
    private Integer needSample;

    @Schema(description = "交接确认选择的工程承接人")
    private Long engineerId;
    private String engineerName;

    @Schema(description = "单位", example = "PCS")
    private String unit;

    @Schema(description = "单价", example = "100.00")
    private BigDecimal unitPrice;

    @Schema(description = "产品编码", example = "P2024001")
    private String productCode;

    @Schema(description = "产品名称", example = "薄膜开关")
    private String productName;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "规格描述")
    private String specification;

    @Schema(description = "客户物料号")
    private String customerMaterialNo;

    @Schema(description = "销售申报的客户确认版本（草稿字段）")
    private String customerVersion;

    @Schema(description = "销售申报的变化说明")
    private String changeDescription;

    @Schema(description = "行备注")
    private String lineRemark;

    @Schema(description = "交期天数")
    private Integer deliveryDays;

    @Schema(description = "预计交期")
    private java.time.LocalDate estimatedDeliveryDate;

    @Schema(description = "创建时间", example = "2026-04-20 10:00:00")
    private Date createTime;

    @Schema(description = "创建人", example = "admin")
    private String createBy;

    @Schema(description = "更新时间", example = "2026-04-20 10:00:00")
    private Date updateTime;

    @Schema(description = "更新人", example = "admin")
    private String updateBy;
}
