package com.jjx.product.service;

import com.jjx.product.domain.dto.ProductDTO;

import java.util.Objects;

/**
 * 单据行内新建产品的草稿整理（dev-20261216-035）：订单、报价、打样共用同一口径。
 * 产品编码与序号由服务端按客户结构分配；名称留空或等于预览编码时跟随真实编码。
 */
public final class ProductDraftFactory {
    private ProductDraftFactory() {}

    public static ProductDTO fromForm(Long customerId, ProductDTO input, String previewCode, String productName,
                                      String unit, String serialNo, String panelType, String panelFeature,
                                      String circuitType, String circuitFeature) {
        ProductDTO draft = new ProductDTO();
        draft.setCustomerId(customerId);
        // 客户名称不在草稿阶段信任调用方：由产品保存入口按 customerId 从客户档案解析并校验（dev-20261218-013）。
        draft.setUnit(unit);
        draft.setSerialNo(serialNo);
        draft.setPanelType(panelType);
        draft.setPanelFeature(panelFeature);
        draft.setCircuitType(circuitType);
        draft.setCircuitFeature(circuitFeature);
        if (input != null) {
            draft.setProductType(input.getProductType());
            draft.setMinOrderQty(input.getMinOrderQty());
            draft.setLeadTime(input.getLeadTime());
            draft.setRemark(input.getRemark());
            draft.setSpecJson(input.getSpecJson());
            draft.setCustomerMaterialNo(input.getCustomerMaterialNo());
        }
        boolean defaultName = productName == null || productName.isBlank()
                || Objects.equals(productName, previewCode);
        draft.setProductName(defaultName ? null : productName.trim());
        return draft;
    }
}
