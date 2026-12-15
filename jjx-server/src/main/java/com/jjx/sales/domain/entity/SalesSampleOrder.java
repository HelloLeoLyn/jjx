package com.jjx.sales.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Date;

/** 样品订单一对一产品扩展。 */
@Data
@TableName("sales_sample_order")
public class SalesSampleOrder {
    @TableId(type = IdType.AUTO)
    private Long sampleOrderId;
    private Long orderId;
    private String sourceType;
    private String sourceNo;
    /** 来源销售订单明细ID；用于同来源明细有效样品单唯一约束（dev-20261215-003）。 */
    private Long sourceItemId;
    private Long productId;
    private String productCode;
    private String productName;
    private String productSpecification;
    private String customerMaterialNo;
    private Integer sampleQty;
    private String unit;
    private BigDecimal unitPrice;
    private BigDecimal amount;
    private String productRemark;
    private Integer sampleStatus;
    private Integer sampleRound;
    private String engineeringNote;
    private String engineeringAcceptor;
    private Date engineeringAcceptTime;
    /** 派单：被派单的工程人员（dev-20261207-020） */
    private Long dispatchToId;
    private String dispatchToName;
    private String dispatchBy;
    private LocalDateTime dispatchTime;
    private String rejectReason;
    private String currentProcess;
    private BigDecimal sampleCost;
    private BigDecimal sampleWorkHours;
    private String sampleTrackingNo;
    private Date sampleSendDate;
    private Date sampleConfirmDate;
    private String confirmBy;
    private String confirmMethod;
    private LocalDateTime confirmTime;
    private LocalDateTime confirmSentTime;
    private String sampleClientName;
    private Long convertedOrderId;
    private Date convertOrderTime;
    private String formalVersion;
    private LocalDateTime lastTransferTime;
    private String createBy;
    private Date createTime;
    private String updateBy;
    private Date updateTime;
    private Integer deleted;
}
