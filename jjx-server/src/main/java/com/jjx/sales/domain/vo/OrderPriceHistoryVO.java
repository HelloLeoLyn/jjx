package com.jjx.sales.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 销售订单历史单价只读行。 */
@Data
public class OrderPriceHistoryVO {
    private Long orderId;
    private String orderNo;
    private LocalDate orderDate;
    private Long productId;
    private String productCode;
    private String productName;
    private String customerMaterialNo;
    private Integer quantity;
    private String unit;
    private BigDecimal unitPrice;
    private String currency;
}
