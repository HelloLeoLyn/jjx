package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 订单确认图读模型（dev-20261215-002）：确认图取订单所用作业规范版本里的 ENG_CFM 附件，
 * 订单本身不再单独上传本单确认图；未绑定版本的历史行按该产品当前最新已发布版本展示。
 */
@Service
@RequiredArgsConstructor
public class OrderConfirmationImageService {
    private final OrderConfirmationQuery query;
    private final WorkSpecBindingService binding;
    private final ProductWorkSpecVersionMapper versions;
    private final ProductWorkSpecItemMapper items;
    private final ObjectMapper json;

    public record FileView(long attachmentId, String fileName, String documentType, String sha256) {}

    public record LineView(long itemId, Long productId, String productCode, String productName,
                           Long versionId, String versionNo, List<FileView> files) {}

    @Transactional(readOnly = true)
    public List<LineView> list(long orderId) {
        if (query.order(orderId) == null) throw new BusinessException("订单不存在");
        List<LineView> result = new ArrayList<>();
        for (Map<String, Object> item : query.items(orderId)) {
            long itemId = item.get("itemId") instanceof Number n ? n.longValue() : 0L;
            Long productId = numberOrNull(item.get("productId"));
            Long versionId = numberOrNull(item.get("specVersionId"));
            ProductWorkSpecVersion version;
            if (versionId != null) {
                version = versions.selectById(versionId);
            } else {
                version = productId == null ? null : binding.latestPublished(productId);
                versionId = version == null ? null : version.getId();
            }
            List<FileView> files = version == null ? List.of() : filesOf(version.getId());
            result.add(new LineView(itemId, productId,
                    Objects.toString(item.get("productCode"), ""),
                    Objects.toString(item.get("productName"), ""),
                    versionId, version == null ? null : version.getVersionNo(), files));
        }
        return result;
    }

    private List<FileView> filesOf(Long versionId) {
        List<FileView> files = new ArrayList<>();
        for (ProductWorkSpecItem entry : items.selectByVersionId(versionId)) {
            String type = entry.getResourceType();
            if (!"DOCSET_FILE".equals(type) && !"DRAWING".equals(type)) continue;
            JsonNode snapshot = parse(entry.getSnapshotJson());
            if (snapshot == null || !"ENG_CFM".equals(snapshot.path("documentType").asText())) continue;
            long attachmentId = snapshot.path("attachmentId").asLong(0);
            if (attachmentId <= 0) continue;
            files.add(new FileView(attachmentId, snapshot.path("fileName").asText(""), "ENG_CFM",
                    snapshot.path("sha256").asText("")));
        }
        return files;
    }

    private JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return json.readTree(raw);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Long numberOrNull(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
