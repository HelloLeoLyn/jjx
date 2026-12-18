package com.jjx.sales.confirmation;

import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 定版发布前校验：未完成订单必须客户已回签，且发布版本 ENG_CFM 确认图与已回签快照一致（dev-20261216-020 / dev-20261218-022）。 */
@Service
@RequiredArgsConstructor
public class SignedConfirmationPublishGuard {
    private final OrderConfirmationImageService images;
    private final CustomerReceiptQuery receipts;

    /** 产品维度未回签未完成订单的阻断说明，供定版预检与发布共用（dev-20261218-022）。 */
    public List<String> unsignedOrderBlockers(Long productId) {
        if (productId == null) return List.of();
        List<String> messages = new ArrayList<>();
        for (Map<String, Object> row : receipts.unsignedOrdersForProduct(productId)) {
            Long orderId = number(row.get("orderId"));
            if (orderId == null || receipts.hasActiveProductionPlan(orderId)) continue;
            String orderNo = Objects.toString(row.get("orderNo"), "#" + orderId);
            messages.add("订单" + orderNo + "客户尚未回签，请先完成客户回签后再定版发布作业规范版本");
        }
        return messages;
    }

    public void requireMatchesSignedImages(ProductWorkSpecVersion version) {
        if (version == null || version.getId() == null || version.getProductId() == null) return;
        List<String> blockers = unsignedOrderBlockers(version.getProductId());
        if (!blockers.isEmpty()) {
            throw new BusinessException(blockers.get(0)
                    + (version.getVersionNo() == null ? "" : " " + version.getVersionNo()));
        }
        List<OrderConfirmationImageService.FileView> published = images.imagesOfVersion(version.getId());
        for (Map<String, Object> row : receipts.signedRowsForProduct(version.getProductId())) {
            Long orderId = number(row.get("orderId"));
            if (orderId != null && receipts.hasActiveProductionPlan(orderId)) continue;
            List<Map<String, Object>> signed = imagesOf(row.get("confirmationImages"));
            if (signed.isEmpty()) continue;
            if (!sameImages(signed, published)) {
                throw new BusinessException("发布版本纳入的确认图与客户回签快照不一致（订单"
                        + (orderId == null ? "" : "#" + orderId)
                        + "），不能静默换图；请纳入已回签确认图，或重新发送确认书并取得客户重新确认");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> imagesOf(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        java.util.ArrayList<Map<String, Object>> result = new java.util.ArrayList<>();
        for (Object entry : list) if (entry instanceof Map<?, ?> map) result.add((Map<String, Object>) map);
        return result;
    }

    private static boolean sameImages(List<Map<String, Object>> signed,
                                      List<OrderConfirmationImageService.FileView> published) {
        Set<String> left = new HashSet<>();
        for (Map<String, Object> image : signed) left.add(identity(number(image.get("attachmentId")),
                Objects.toString(image.get("sha256"), "")));
        Set<String> right = new HashSet<>();
        for (var image : published) right.add(identity(image.attachmentId(), image.sha256()));
        return left.equals(right);
    }

    private static String identity(Long attachmentId, String sha256) {
        return (attachmentId == null ? 0 : attachmentId) + ":" + sha256.toLowerCase();
    }

    private static Long number(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }
}
