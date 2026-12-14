package com.jjx.product.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 产品VO
 */
@Data
public class ProductVo {

    /** 产品ID */
    private Long productId;

    /** 产品编码 */
    private String productCode;

    /** 服务端从产品编码派生的唯一机种号。 */
    private String machineModel;

    /** 产品名称 */
    private String productName;

    /** 产品档案维护的客户物料号。 */
    private String customerMaterialNo;

    /** 分类ID */
    private Long categoryId;

    /** 分类名称 */
    private String categoryName;

    /** 客户ID（2026-08-10 产品关联客户） */
    private Long customerId;

    /** 客户名称（冗余） */
    private String customerName;

    /** 产品类型 */
    private String productType;

    /** 规格参数（JSON字符串） */
    private String specJson;

    /** 基础售价 */
    private BigDecimal basePrice;

    /** 标准成本 */
    private BigDecimal costPrice;

    /** 最小起订量 */
    private Integer minOrderQty;

    /** 标准交期(天) */
    private Integer leadTime;

    /** 产品状态 */
    private Integer productStatus;

    /** 当前BOM ID */
    private Long currentBomId;

    /**  bom名称 */
    private String bomName;

    /** bom code */
    private String bomCode;

    /** bom version */
    private String bomVersion;

    /** 当前工艺路线ID */
    private Long currentRouteId;

    /** 当前工艺路线name */
    private String routeName;

    /** 当前工艺路线编码 */
    private String routeCode;

    /** 当前工艺路线version */
    private String routeVersion;

    /** 备注 */
    private String remark;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 单位 */
    private String unit;

    /** 产品主方案并发版本；首次新建 BOM 设主时由前端原样回传（dev-20261111-004）。 */
    private Integer schemeRevision;
}
