package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublishSupport;
import com.jjx.event.outbox.AsyncEventOutboxService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 客户回签登记：回签件 + 确认人/方式/时间 + 确认时各产品规范版本快照；登记后订单进入已确认。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomerReceiptService {
    private static final String PERM_VIEW = "sales:order:view";
    private static final String PERM_EDIT = "sales:order:confirmation:receipt:edit";
    private final OrderConfirmationQuery confirmationQuery;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationDocumentQuery documents;
    private final CustomerReceiptQuery query;
    private final CustomerReceiptRepository repository;
    private final OrderMapper orders;
    /** 003：客户回签后的齐套/成品预留/通知统一异步落 outbox，由独立 worker 执行。 */
    private final AsyncEventOutboxService asyncEventOutbox;
    private final ProductWorkSpecVersionMapper versions;
    private final ObjectMapper json;

    public record Request(Long documentId, String confirmMethod, String confirmedBy,
                          LocalDateTime confirmedAt, String remark, long attachmentId) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long orderId) {
        StpUtil.checkPermission(PERM_VIEW);
        if (confirmationQuery.order(orderId) == null) throw new BusinessException("订单不存在");
        return query.list(orderId);
    }

    @Transactional(rollbackFor = Exception.class)
    public long confirm(long orderId, Request request) {
        StpUtil.checkPermission(PERM_EDIT);
        if (request == null || request.attachmentId() <= 0)
            throw new BusinessException("请上传客户回签件");
        String method = text(request.confirmMethod(), 100, "客户确认方式");
        String customer = text(request.confirmedBy(), 100, "客户确认人");
        String remark = request.remark() == null ? "" : request.remark().trim();
        if (remark.length() > 1000) throw new BusinessException("备注不能超过1000字");
        if (request.confirmedAt() == null || request.confirmedAt().isAfter(LocalDateTime.now()))
            throw new BusinessException("客户确认时间无效");

        SalesOrder order = orders.selectByIdForUpdate(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        // 重复点击/重复提交同一回签（同版本+同附件）幂等返回已有记录，不重复写单/发事件。
        if (request.documentId() != null && request.documentId() > 0) {
            Long replayId = query.replayReceiptId(orderId, request.documentId(), request.attachmentId());
            if (replayId != null && replayId > 0) return replayId;
        }
        if (!SalesOrderStatusEnum.APPROVED.getValue().equals(order.getOrderStatus()))
            throw new BusinessException("只有已审核订单可登记客户确认");
        List<Map<String, Object>> items = confirmationQuery.items(orderId);
        if (items.isEmpty()) throw new BusinessException("订单无明细，不能登记客户确认");
        // 硬校验：所有明细确认结论必须齐套（复用确认子流程唯一规则，不信任前端）。
        OrderConfirmation.Summary summary = confirmations.requireReady(orderId);
        Map<String, Object> latestSent = documents.latestSent(orderId);
        if (latestSent == null)
            throw new BusinessException("确认书尚未发送，请先发送确认书后再登记客户回签");
        long documentId = ((Number) latestSent.get("id")).longValue();
        int documentVersionNo = ((Number) latestSent.get("versionNo")).intValue();
        if (request.documentId() == null || request.documentId() != documentId)
            throw new BusinessException("客户回签必须对应最新已发送的确认书版本，旧版本已作废，请刷新后重试");
        // 回签必须对应最新快照：校验确认书冻结版本哈希，且逐明细结论与当前齐套结论一致。
        Map<String, Object> document = documents.version(orderId, documentId);
        if (document == null) throw new BusinessException("确认书版本不存在");
        String snapshotJson = Objects.toString(document.get("snapshotJson"), "");
        if (!sha256(snapshotJson).equals(Objects.toString(document.get("sha256"), "")))
            throw new BusinessException("确认书版本校验失败，请重新发送确认书");
        JsonNode snapshot;
        try {
            snapshot = json.readTree(snapshotJson);
        } catch (Exception error) {
            throw new BusinessException("确认书快照内容损坏，请重新发送确认书");
        }
        JsonNode snapshotItems = snapshot.path("items");
        if (!snapshotItems.isArray() || snapshotItems.size() != summary.lines().size())
            throw new BusinessException("确认书内容已变化，请重新发送确认书后再登记客户回签");
        for (var line : summary.lines()) {
            JsonNode matched = null;
            for (JsonNode node : snapshotItems)
                if (node.path("itemId").asLong() == line.itemId()) { matched = node; break; }
            if (matched == null || line.record() == null
                    || matched.path("confirmationRecordId").asLong() != line.record().id())
                throw new BusinessException("确认书内容已变化，请重新发送确认书后再登记客户回签");
        }
        repository.lockAttachment(request.attachmentId());
        var file = confirmationQuery.attachment(request.attachmentId());
        Object deleted = file == null ? null : file.get("deleted");
        boolean active = Boolean.FALSE.equals(deleted) || deleted instanceof Number n && n.intValue() == 0;
        String mime = file == null ? "" : Objects.toString(file.get("fileType"), "");
        if (file == null || !belongsToOrder(file, orderId, request.attachmentId(), documentId)
                || !"BOUND".equals(file.get("uploadState"))
                || !active || !(mime.equals("application/pdf") || mime.startsWith("image/"))
                || !Objects.toString(file.get("sha256"), "").matches("[a-fA-F0-9]{64}"))
            throw new BusinessException("客户回签件无效或不属于当前订单");
        String operator = SecurityUtils.getUsername();
        if (operator == null || operator.isBlank()) throw new BusinessException("无法确认操作人");
        String specSnapshot = specSnapshot(snapshotItems, items);
        long receiptId = repository.append(orderId, documentId, documentVersionNo, method, customer,
                request.confirmedAt(), remark, request.attachmentId(), file.get("sha256").toString(), operator, specSnapshot);
        // dev-20261217-020：恢复回签后逐明细推进确认阶段，历史基准查询只认 CUSTOMER_CONFIRMED。
        String evidence = "客户回签 #" + receiptId + "，确认书 V" + documentVersionNo
                + "，附件 #" + request.attachmentId();
        for (var line : summary.lines())
            confirmations.customerConfirmed(orderId, line.itemId(), line.record().id(), evidence);
        int changed = orders.updateStatusWithCheck(orderId, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue());
        if (changed != 1) throw new BusinessException("订单状态已变化，请刷新后重试");
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setConfirmBy(customer);
        update.setConfirmMethod(method);
        update.setConfirmTime(request.confirmedAt());
        orders.updateById(update);
        // 003：回签后通知异步执行；确认事务只持久化事件。
        // 004：本单齐套与成品预留统一在生成生产计划动作尝试，回签事件不再自动触发。
        var payload = EventPublishSupport.payload("order", orderId, order.getOrderNo());
        payload.put("salesOrderId", orderId);
        payload.put("orderNo", order.getOrderNo());
        payload.put("customerName", order.getCustomerName());
        payload.put("orderStatus", SalesOrderStatusEnum.CONFIRMED.getValue());
        asyncEventOutbox.enqueue(AsyncEventOutboxService.ORDER_CONFIRMED, "order", orderId,
                order.getOrderNo(), payload, "order.confirmed:" + orderId);
        asyncEventOutbox.markGlobalShortageDirty();
        return receiptId;
    }

    private boolean belongsToOrder(Map<String, Object> file, long orderId, long attachmentId, long latestDocumentId) {
        String bizType = Objects.toString(file.get("bizType"), "");
        long bizId = file.get("bizId") instanceof Number n ? n.longValue() : 0;
        if ("sales_order".equals(bizType) && bizId == orderId) return true;
        // 新流程回签件挂最新已发送确认书版本；旧版本附件不再作为新回签依据。
        if ("sales_order_confirmation_document".equals(bizType)
                && bizId == latestDocumentId
                && query.confirmationDocumentBelongsToOrder(bizId, orderId)) return true;
        return query.attachmentRefsOrder(attachmentId, orderId);
    }

    /** 回签冻结的是已发送确认书快照里的确认图与规范版本；历史缺字段时才回退当前规范。 */
    private String specSnapshot(JsonNode snapshotItems, List<Map<String, Object>> items) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode node : snapshotItems) {
            Long itemId = node.hasNonNull("itemId") ? node.get("itemId").asLong() : null;
            Map<String, Object> current = items.stream()
                    .filter(item -> itemId != null && Objects.equals(numberOrNull(item.get("itemId")), itemId))
                    .findFirst().orElse(Map.of());
            Long productId = node.hasNonNull("productId") ? node.get("productId").asLong()
                    : numberOrNull(current.get("productId"));
            if (productId == null) continue;
            Long versionId = node.hasNonNull("confirmationSourceVersionId")
                    ? node.get("confirmationSourceVersionId").asLong() : null;
            String versionNo = node.hasNonNull("confirmationSourceVersionNo")
                    ? node.get("confirmationSourceVersionNo").asText() : null;
            String versionStatus = node.hasNonNull("confirmationSourceStatus")
                    ? node.get("confirmationSourceStatus").asText() : null;
            if (versionId == null) {
                Long bound = numberOrNull(current.get("specVersionId"));
                ProductWorkSpecVersion version = bound != null ? versions.selectById(bound)
                        : versions.selectLatestPublished(productId);
                versionId = version == null ? null : version.getId();
                versionNo = version == null ? null : version.getVersionNo();
                versionStatus = version == null ? null : version.getStatus();
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", itemId);
            row.put("productId", productId);
            row.put("productCode", node.path("productCode").asText(Objects.toString(current.get("productCode"), "")));
            row.put("productName", node.path("productName").asText(Objects.toString(current.get("productName"), "")));
            row.put("versionId", versionId);
            row.put("versionNo", versionNo);
            row.put("versionStatus", versionStatus);
            List<Map<String, Object>> confirmationImages = new ArrayList<>();
            JsonNode frozenImages = node.get("confirmationImages");
            if (frozenImages != null && frozenImages.isArray()) {
                for (JsonNode image : frozenImages) {
                    Map<String, Object> file = new LinkedHashMap<>();
                    file.put("attachmentId", image.path("attachmentId").asLong());
                    file.put("fileName", image.path("fileName").asText(""));
                    file.put("documentType", image.path("documentType").asText(""));
                    file.put("sha256", image.path("sha256").asText(""));
                    file.put("version", image.path("version").asText(""));
                    confirmationImages.add(file);
                }
            }
            if (confirmationImages.isEmpty()) {
                JsonNode legacyImage = node.get("image");
                if (legacyImage != null && legacyImage.isObject()) {
                    Map<String, Object> file = new LinkedHashMap<>();
                    file.put("attachmentId", legacyImage.path("attachmentId").asLong());
                    file.put("fileName", "");
                    file.put("documentType", "ORDER_CONFIRMATION");
                    file.put("sha256", legacyImage.path("sha256").asText(""));
                    file.put("version", legacyImage.path("version").asText(""));
                    confirmationImages.add(file);
                }
            }
            if (!confirmationImages.isEmpty()) row.put("confirmationImages", confirmationImages);
            JsonNode legacyImage = node.get("image");
            if (legacyImage != null && legacyImage.isObject()) row.put("image", json.convertValue(legacyImage, Map.class));
            rows.add(row);
        }
        try {
            return json.writeValueAsString(rows);
        } catch (Exception error) {
            throw new IllegalStateException("客户回签规范版本/确认图快照写入失败", error);
        }
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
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

    private static String text(String value, int max, String name) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty() || trimmed.length() > max) throw new BusinessException(name + "不能为空或超过" + max + "字");
        return trimmed;
    }
}
