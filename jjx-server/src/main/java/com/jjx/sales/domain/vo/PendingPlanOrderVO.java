package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Date;

/** 生产订单页「待排产」列表行（已回签、尚无活动 PLAN，dev-20261215-004）。 */
@Data
public class PendingPlanOrderVO {
    private Long orderId;
    private String orderNo;
    private String customerName;
    private Integer orderStatus;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private Date deliveryDate;
    private Integer totalQuantity;
    private BigDecimal finalAmount;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime confirmedAt;
}
