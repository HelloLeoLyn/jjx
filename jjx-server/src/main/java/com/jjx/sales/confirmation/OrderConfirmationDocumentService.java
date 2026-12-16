package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 订单确认书版本：后端齐套门禁通过后冻结全部打印依据，旧版本不可覆盖。 */
@Service
@RequiredArgsConstructor
public class OrderConfirmationDocumentService {
    private final OrderConfirmationDocumentQuery query;
    private final OrderConfirmationDocumentRepository repository;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationImageService images;
    private final SysConfigService config;
    private final ObjectMapper json;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> generate(long orderId) {
        StpUtil.checkPermission("sales:order:edit");
        repository.lockOrder(orderId);
        Map<String, Object> order = query.order(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        requireSendable(order, "订单尚未审核通过或已取消，不能生成确认书");
        OrderConfirmation.Summary summary = confirmations.requireReady(orderId);
        ObjectNode snapshot = buildSnapshot(orderId, order, summary, "订单明细尚未齐套，不能生成确认书");
        String raw = snapshot.toString();
        String operator = operator();
        int versionNo = repository.nextVersion(orderId);
        long id = repository.append(orderId, versionNo, raw, sha256(raw), operator);
        return readVersion(orderId, id);
    }

    /** 发送确认书：一次完成生成冻结版本 + 记录发送时间/发送人；内容未变时幂等返回最新已发送版本。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> send(long orderId) {
        StpUtil.checkPermission("sales:order:edit");
        repository.lockOrder(orderId);
        Map<String, Object> order = query.order(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        requireSendable(order, "订单尚未审核通过或已取消，不能发送确认书");
        OrderConfirmation.Summary summary = confirmations.requireReady(orderId);
        ObjectNode snapshot = buildSnapshot(orderId, order, summary, "订单明细尚未齐套，不能发送确认书");
        String raw = snapshot.toString();
        String sha = sha256(raw);
        String operator = operator();
        Map<String, Object> latestSent = query.latestSent(orderId);
        // 内容未变时幂等返回：按 JSON 语义比对最新已发送快照，历史行经 531 迁移后文本已规范化，
        // 不能只比原始字符串哈希；readVersion 仍按列文本校验 sha256。
        if (latestSent != null && sameSnapshot(raw, Objects.toString(latestSent.get("snapshotJson"), "")))
            return readVersion(orderId, ((Number) latestSent.get("id")).longValue());
        int versionNo = repository.nextVersion(orderId);
        long id = repository.appendSent(orderId, versionNo, raw, sha, operator);
        return readVersion(orderId, id);
    }

    private void requireSendable(Map<String, Object> order, String message) {
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValue(((Number) order.get("orderStatus")).intValue());
        if (status == SalesOrderStatusEnum.DRAFT || status == SalesOrderStatusEnum.PENDING_REVIEW
                || status == SalesOrderStatusEnum.REVIEWING || status == SalesOrderStatusEnum.REJECTED
                || status == SalesOrderStatusEnum.CANCELLED)
            throw new BusinessException(message);
    }

    private String operator() {
        String operator = SecurityUtils.getUsername();
        if (operator == null || operator.isBlank()) throw new BusinessException("无法确认操作人");
        return operator;
    }

    private ObjectNode buildSnapshot(long orderId, Map<String, Object> order, OrderConfirmation.Summary summary,
                                     String incompleteMessage) {
        var items = query.items(orderId);
        if (items.isEmpty() || items.size() != summary.lines().size()) throw new BusinessException("订单明细与确认结论不一致");
        ObjectNode snapshot = json.createObjectNode();
        snapshot.put("schema", 1);
        snapshot.set("order", json.valueToTree(order));
        ObjectNode company = snapshot.putObject("company");
        for (String key : List.of("name", "address", "phone", "email", "logo"))
            company.put(key, config.getValue("company_" + key));
        var frozenItems = snapshot.putArray("items");
        for (int index = 0; index < items.size(); index++) {
            Map<String, Object> item = items.get(index);
            var line = summary.lines().get(index);
            long itemId = ((Number) item.get("itemId")).longValue();
            if (line.itemId() != itemId || line.record() == null
                    || (line.flow() != OrderConfirmation.Flow.READY
                    && line.flow() != OrderConfirmation.Flow.CUSTOMER_CONFIRMED))
                throw new BusinessException(incompleteMessage);
            ObjectNode frozen = json.valueToTree(item);
            var record = line.record();
            frozen.put("confirmationRecordId", record.id());
            frozen.put("conclusion", record.conclusion().name());
            if (record.historyId() == null) frozen.putNull("historyRecordId");
            else frozen.put("historyRecordId", record.historyId());
            frozen.put("specVersionNo", record.basis().specVersionId() == null ? ""
                    : query.specVersion(record.basis().specVersionId()));
            frozen.put("engineeringFingerprint", record.basis().fingerprint());
            if (record.image() != null) frozen.set("image", record.image().deepCopy());
            var source = images.resolveLine(item);
            if (source.versionId() == null) frozen.putNull("confirmationSourceVersionId");
            else frozen.put("confirmationSourceVersionId", source.versionId());
            if (source.versionNo() == null) frozen.putNull("confirmationSourceVersionNo");
            else frozen.put("confirmationSourceVersionNo", source.versionNo());
            if (source.status() == null) frozen.putNull("confirmationSourceStatus");
            else frozen.put("confirmationSourceStatus", source.status());
            var frozenImages = frozen.putArray("confirmationImages");
            if (record.conclusion() != OrderConfirmation.Conclusion.NO_CONFIRMATION) {
                if (source.files() != null && !source.files().isEmpty()) {
                    for (var file : source.files()) {
                        var frozenImage = frozenImages.addObject();
                        frozenImage.put("attachmentId", file.attachmentId());
                        frozenImage.put("fileName", file.fileName());
                        frozenImage.put("documentType", file.documentType());
                        frozenImage.put("sha256", file.sha256());
                        frozenImage.put("version", file.version());
                    }
                } else if (record.image() != null) {
                    var frozenImage = frozenImages.addObject();
                    frozenImage.put("attachmentId", record.image().path("attachmentId").asLong());
                    frozenImage.put("fileName", "");
                    frozenImage.put("documentType", "ORDER_CONFIRMATION");
                    frozenImage.put("sha256", record.image().path("sha256").asText(""));
                    frozenImage.put("version", record.image().path("version").asText(""));
                }
                if (frozenImages.size() == 0) throw new BusinessException(incompleteMessage);
            }
            frozenItems.add(frozen);
        }
        return snapshot;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(long orderId) {
        StpUtil.checkPermission("sales:order:view");
        if (query.order(orderId) == null) throw new BusinessException("订单不存在");
        return query.versions(orderId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long orderId, long documentId) {
        StpUtil.checkPermission("sales:order:view");
        return readVersion(orderId, documentId);
    }

    private Map<String, Object> readVersion(long orderId, long documentId) {
        var result = query.version(orderId, documentId);
        if (result == null) throw new BusinessException(404, "确认书版本不存在");
        try {
            String raw = (String) result.remove("snapshotJson");
            JsonNode snapshot = json.readTree(raw);
            if (!sha256(raw).equals(result.get("sha256"))) throw new BusinessException("确认书版本校验失败");
            result.put("snapshot", snapshot);
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException("确认书版本内容损坏");
        }
    }

    private boolean sameSnapshot(String left, String right) {
        try {
            JsonNode leftNode = json.readTree(left);
            JsonNode rightNode = json.readTree(right);
            return leftNode != null && leftNode.equals(rightNode);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            return false;
        }
    }

    private String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
