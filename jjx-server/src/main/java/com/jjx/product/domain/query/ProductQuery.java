package com.jjx.product.domain.query;

import com.jjx.common.core.page.PageQuery;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 产品查询参数
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ProductQuery extends PageQuery {

    /** 产品编码 */
    private String productCode;

    /** 产品名称 */
    private String productName;

    /** 通用关键字：机种号/产品编码/产品名称任一包含（产品菲林工作台使用）。 */
    private String keyword;

    /** 分类ID */
    private Long categoryId;

    /** 产品类型 */
    private String productType;

    /** 产品状态 */
    private String productStatus;

    /**
     * 开始日期
     */
    private String startDate;
    /**
     * 结束日期
     */
    private String endDate;

    /**
     * 客户ID（专属客户过滤：定制产品都有固定客户，DEV-1121）
     */
    private Long customerId;
}
