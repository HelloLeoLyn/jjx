package com.jjx.product.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.jjx.common.core.page.PageResult;
import com.jjx.product.domain.dto.ProductDTO;
import com.jjx.product.domain.dto.ProductUpdateDTO;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.query.ProductQuery;
import com.jjx.product.domain.vo.ProductFullVO;
import com.jjx.product.domain.vo.ProductVo;

import java.util.List;

/**
 * 产品Service接口
 */
public interface IProductService extends IService<Product> {

    /**
     * 获取产品列表（带分页）
     */
    List<ProductVo> getProductList(ProductQuery query);

    /**
     * 获取产品列表（带分页）
     */
    PageResult<ProductVo> getProductPage(ProductQuery query);

    /**
     * 获取产品完整信息列表（带分页）
     */
    PageResult<ProductVo> getProductFullPage(ProductQuery query);

    /**
     * 获取产品详情
     */
    ProductVo getProductDetail(Long productId);

    /**
     * 检查产品编码是否唯一
     */
    boolean checkProductCodeUnique(String productCode, Long productId);

    /**
     * 检查产品名称是否唯一
     */
    boolean checkProductNameUnique(String productName, Long productId);

    /**
     * 发布产品
     */
    boolean releaseProduct(Long productId);

    /**
     * 停用产品
     */
    boolean obsoleteProduct(Long productId);

    /**
     * 批量删除产品（仅「开发中」草稿且无业务引用时允许物理删除；级联清理档案残留）
     */
    void deleteProducts(List<Long> productIds);

    /**
     * 根据分类获取产品列表
     */
    List<Product> getProductsByCategory(Long categoryId);

    /**
     * 搜索产品（DEV-1121：支持按专属客户过滤，customerId 可空）
     *
     * @param scope 状态范围：null/"released"=仅已发布（默认，销售等对外场景）；
     *              "active"=除 停产/取消 外均可选（建档场景：BOM/工艺路线）
     */
    List<Product> searchProducts(String keyword, Long customerId, String scope);

    /**
     * 新增产品
     */
    Long addProduct(ProductDTO productDTO);

    /**
     * 单据行内新建产品：保存时锁客户行并分配序号，同一客户的自动取号在事务内串行。
     * 订单、报价、打样共用（dev-20261216-035）。
     */
    void allocateOrderDraftSerials(Long customerId, List<ProductDTO> drafts);

    /**
     * 产品编辑变更明细（供 @Log detail 展示，无变更返回 null）
     */
    String buildEditDetail(ProductDTO productDTO);

    /** 校验产品是否处于可编辑状态。 */
    void validateEditable(Long productId);

    String getProductCode(String categoryCode);

    ProductFullVO getFullProductDetail(Long productId);

    boolean submitProduct(Long productId);

    boolean approveProduct(ProductUpdateDTO dto);

    boolean rejectProduct(ProductUpdateDTO dto);

    /**
     * 取消产品（取消审核/取消发布）
     */
    boolean cancelProduct(Long productId);

    /**
     * 根据客户ID生成流水号（3位数字）
     */
    String generateSerialNo(Long customerId);

    /**
     * 自动建档/保存统一解析客户名称：按 customer_id 单表读客户档案；
     * 客户不存在或档案缺少客户名称时抛出业务异常，禁止写入空名称（dev-20261218-013）。
     */
    String requireCustomerName(Long customerId);

    /**
     * 样品询价/报价建档草稿产品（2026-08-08）：同编码已存在则复用，否则新建（状态=开发中1，标记来源）
     */
    Long ensureDraftProduct(String productCode, String productName, String unit, String source);

    /** 样品单据建档草稿产品，并记录定制客户归属。 */
    Long ensureDraftProduct(String productCode, String productName, String unit, String source, Long customerId);

    /**
     * 建档草稿产品（带编码参数，2026-09-02）：面板/线路/流水号写入 product.spec_json
     * 供样品报价建档使用；参数不落报价明细表（已弃用），以产品档案为权威来源
     */
    Long ensureDraftProduct(String productCode, String productName, String unit, String source,
                            Long customerId, String serialNo, String panelType,
                            String panelFeature, String circuitType, String circuitFeature);

    /**
     * 作废联动清理（2026-08-08）：来源匹配+开发中+无单据明细引用 → 置取消(8)
     * @return 是否已置取消
     */
    boolean cleanupDraftProduct(Long productId, String source);
}
