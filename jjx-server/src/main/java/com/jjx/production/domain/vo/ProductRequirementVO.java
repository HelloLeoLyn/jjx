package com.jjx.production.domain.vo;

import lombok.Data;
import java.math.BigDecimal;

/** 顶层成品需求与现货抵扣；生产数量由服务端计算一次，下达工单不得再次抵扣。 */
@Data
public class ProductRequirementVO {
    private java.util.List<RequirementSupplyVO> supplies = new java.util.ArrayList<>();
    private BigDecimal demandQuantity;
    private BigDecimal stockOnHand;
    private BigDecimal stockReserved;
    private BigDecimal safeStock;
    private Boolean safeStockDeducted;
    private BigDecimal availableForDemand;
    private BigDecimal allocatedStock;
    private String productionQtyExact;
    private BigDecimal productionQtyApprox;
}
