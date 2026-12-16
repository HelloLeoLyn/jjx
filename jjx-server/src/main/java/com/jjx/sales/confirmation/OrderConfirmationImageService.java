package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 订单确认图读模型（dev-20261215-002 / dev-20261216-020）：确认图取作业规范 ENG_CFM 附件。
 * 未绑定版本时优先当前未发布草稿/待审核行，其次最新已发布版本；不要求订单明细已绑定已发布版本。
 */
@Service
@RequiredArgsConstructor
public class OrderConfirmationImageService {
    private final OrderConfirmationQuery query;
    private final ObjectMapper json;

    public record FileView(long attachmentId, String fileName, String documentType, String sha256, String version) {}

    public record SourceView(Long versionId, String versionNo, String status, List<FileView> files) {}

    public record LineView(long itemId, Long productId, String productCode, String productName,
                           Long versionId, String versionNo, String versionStatus, List<FileView> files) {}

    @Transactional(readOnly = true)
    public List<LineView> list(long orderId) {
        if (query.order(orderId) == null) throw new BusinessException("订单不存在");
        List<LineView> result = new ArrayList<>();
        for (Map<String, Object> item : query.items(orderId)) {
            long itemId = item.get("itemId") instanceof Number n ? n.longValue() : 0L;
            SourceView source = resolveLine(item);
            result.add(new LineView(itemId, numberOrNull(item.get("productId")),
                    Objects.toString(item.get("productCode"), ""),
                    Objects.toString(item.get("productName"), ""),
                    source.versionId(), source.versionNo(), source.status(), source.files()));
        }
        return result;
    }

    /**
     * 解析订单明细可发送的确认图来源：当前作业规范草稿/待审核 → 最新已发布 → 订单历史绑定版本。
     * 有草稿时只认草稿，不静默回退到旧已发布图；订单未绑定已发布版本也可以发送。
     */
    public SourceView resolveLine(Map<String, Object> item) {
        Long productId = numberOrNull(item.get("productId"));
        Map<String, Object> chosen = productId == null ? null : available(query.activeVersion(productId));
        if (chosen == null && productId != null) chosen = available(query.latestPublished(productId));
        if (chosen == null) {
            Long bound = numberOrNull(item.get("specVersionId"));
            if (bound != null) chosen = available(query.version(bound));
        }
        if (chosen == null) return new SourceView(null, null, null, List.of());
        return new SourceView(numberOrNull(chosen.get("versionId")),
                textOrNull(chosen.get("versionNo")), textOrNull(chosen.get("status")), filesOf(chosen));
    }

    private static Map<String, Object> available(Map<String, Object> version) {
        return version == null || numberOrNull(version.get("versionId")) == null ? null : version;
    }

    public List<FileView> imagesOfVersion(long versionId) {
        Map<String, Object> version = query.version(versionId);
        return version == null ? List.of() : filesOf(version);
    }

    private List<FileView> filesOf(Map<String, Object> version) {
        Long versionId = numberOrNull(version.get("versionId"));
        if (versionId == null) return List.of();
        String status = Objects.toString(version.get("status"), "");
        LinkedHashMap<Long, FileView> files = new LinkedHashMap<>();
        for (Map<String, Object> row : query.spec(versionId)) {
            String type = Objects.toString(row.get("resourceType"), "");
            JsonNode snapshot = parse(text(row.get("snapshot")));
            if (snapshot == null) continue;
            if ("DRAFT".equals(status)) {
                if (!"SPEC_JSON".equals(type)) continue;
                for (JsonNode entry : snapshot.path("draftAttachments")) {
                    if (!entry.isObject() || !"ENG_CFM".equals(entry.path("documentType").asText())) continue;
                    addFile(files, entry, entry.path("displayName").asText(entry.path("fileName").asText("")));
                }
            } else {
                if (!"DOCSET_FILE".equals(type) && !"DRAWING".equals(type)) continue;
                if (!"ENG_CFM".equals(snapshot.path("documentType").asText())) continue;
                addFile(files, snapshot, snapshot.path("fileName").asText(""));
            }
        }
        return new ArrayList<>(files.values());
    }

    private void addFile(Map<Long, FileView> files, JsonNode entry, String fallbackName) {
        long attachmentId = entry.path("attachmentId").asLong(0);
        if (attachmentId <= 0) return;
        Map<String, Object> attachment = query.attachment(attachmentId);
        if (attachment == null || !active(attachment) || !"BOUND".equals(attachment.get("uploadState"))) return;
        String sha = Objects.toString(attachment.get("sha256"), "");
        if (!sha.matches("[a-fA-F0-9]{64}")) return;
        String snapshotSha = entry.path("sha256").asText("");
        if (!snapshotSha.isBlank() && !snapshotSha.equalsIgnoreCase(sha)) return;
        String fileName = fallbackName == null ? "" : fallbackName.trim();
        if (fileName.isBlank()) fileName = Objects.toString(attachment.get("fileName"), "");
        files.putIfAbsent(attachmentId, new FileView(attachmentId, fileName, "ENG_CFM", sha,
                Objects.toString(attachment.get("version"), "")));
    }

    private static boolean active(Map<String, Object> attachment) {
        Object deleted = attachment.get("deleted");
        return Boolean.FALSE.equals(deleted) || deleted instanceof Number n && n.intValue() == 0;
    }

    private String text(Object value) {
        return value == null ? null : value.toString();
    }

    private JsonNode parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return json.readTree(raw);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String textOrNull(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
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
