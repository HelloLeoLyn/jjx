package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 订单确认书版本：后端齐套门禁通过后冻结全部打印依据，旧版本不可覆盖。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderConfirmationDocumentService {
    public static final String AUDIT_MODULE = "销售订单确认书";
    public static final String AUDIT_BIZ_TYPE = "order";
    public static final String AUDIT_ACTION_SEND = "发送确认书";
    public static final String AUDIT_ACTION_RESEND = "重新发送确认书";
    public static final String AUDIT_ACTION_SEND_NEW_VERSION = "发送确认书新版本";

    /** 列表/弹窗识别的确认书发送状态；判定统一在服务端完成。 */
    public enum DocumentState { UNSENT, SENT, CHANGED, SIGNED, CONFIRMED, LOCKED }

    private final OrderConfirmationDocumentQuery query;
    private final OrderConfirmationDocumentRepository repository;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationImageService images;
    private final CustomerReceiptQuery receipts;
    private final LogSaveService logSaveService;
    private final SysConfigService config;
    private final ObjectMapper json;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> generate(long orderId) {
        StpUtil.checkPermission("sales:order:edit");
        repository.lockOrder(orderId);
        Map<String, Object> order = query.order(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        requireGeneratable(order, "订单尚未审核通过或已取消，不能生成确认书");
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
        requireSendable(orderId, order);
        OrderConfirmation.Summary summary = confirmations.requireReady(orderId);
        ObjectNode snapshot = buildSnapshot(orderId, order, summary, "订单明细尚未齐套，不能发送确认书");
        String raw = snapshot.toString();
        String sha = sha256(raw);
        String operator = operator();
        Map<String, Object> latestSent = query.latestSent(orderId);
        // 内容未变时幂等返回：按 JSON 语义比对最新已发送快照，历史行经 531 迁移后文本已规范化，
        // 不能只比原始字符串哈希；readVersion 仍按列文本校验 sha256。
        if (latestSent != null && sameSnapshot(raw, Objects.toString(latestSent.get("snapshotJson"), ""))) {
            Map<String, Object> result = readVersion(orderId, ((Number) latestSent.get("id")).longValue());
            auditSend(orderId, result, AUDIT_ACTION_RESEND, true, false);
            return withSendResult(result, AUDIT_ACTION_RESEND, true, false);
        }
        int versionNo = repository.nextVersion(orderId);
        long id = repository.appendSent(orderId, versionNo, raw, sha, operator);
        Map<String, Object> result = readVersion(orderId, id);
        boolean resend = latestSent != null;
        String action = resend ? AUDIT_ACTION_SEND_NEW_VERSION : AUDIT_ACTION_SEND;
        auditSend(orderId, result, action, resend, true);
        return withSendResult(result, action, resend, true);
    }

    /**
     * 发送/重发状态与记录：内容是否变化由服务端按当前快照与最新已发送快照判定，
     * 列表、发送弹窗与客户回签入口共用同一结果。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> sendStatus(long orderId) {
        StpUtil.checkPermission("sales:order:view");
        Map<String, Object> order = query.order(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        int orderStatusValue = ((Number) order.get("orderStatus")).intValue();
        SalesOrderStatusEnum orderStatus = SalesOrderStatusEnum.getByValue(orderStatusValue);
        boolean signed = receipts.existsForOrder(orderId);
        Map<String, Object> latestSent = query.latestSent(orderId);
        boolean ready = false;
        boolean contentChanged = false;
        if (orderStatus == SalesOrderStatusEnum.APPROVED && !signed) {
            try {
                OrderConfirmation.Summary summary = confirmations.summary(orderId);
                if (summary.flow() == OrderConfirmation.Flow.READY
                        || summary.flow() == OrderConfirmation.Flow.CUSTOMER_CONFIRMED) {
                    ObjectNode current = buildSnapshot(orderId, order, summary, "订单明细尚未齐套，不能发送确认书");
                    ready = true;
                    if (latestSent != null)
                        contentChanged = !sameSnapshot(current.toString(),
                                Objects.toString(latestSent.get("snapshotJson"), ""));
                } else if (latestSent != null) {
                    contentChanged = true;
                }
            } catch (BusinessException error) {
                ready = false;
                if (latestSent != null) contentChanged = true;
            }
        }
        DocumentState state;
        if (signed) state = DocumentState.SIGNED;
        else if (orderStatus == SalesOrderStatusEnum.CONFIRMED) state = DocumentState.CONFIRMED;
        else if (orderStatus != SalesOrderStatusEnum.APPROVED) state = DocumentState.LOCKED;
        else if (latestSent == null) state = DocumentState.UNSENT;
        else if (contentChanged) state = DocumentState.CHANGED;
        else state = DocumentState.SENT;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("orderStatus", orderStatusValue);
        result.put("signed", signed);
        result.put("ready", ready);
        result.put("sendable", orderStatus == SalesOrderStatusEnum.APPROVED && !signed && ready);
        result.put("contentChanged", contentChanged);
        result.put("state", state.name());
        result.put("latestSent", latestSentSummary(latestSent));
        result.put("sendRecords", sendRecords(orderId));
        return result;
    }

    private Map<String, Object> withSendResult(Map<String, Object> result, String action,
                                               boolean resend, boolean versionCreated) {
        result.put("sendAction", action);
        result.put("resend", resend);
        result.put("versionCreated", versionCreated);
        return result;
    }

    private void requireGeneratable(Map<String, Object> order, String message) {
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValue(((Number) order.get("orderStatus")).intValue());
        if (status == SalesOrderStatusEnum.DRAFT || status == SalesOrderStatusEnum.PENDING_REVIEW
                || status == SalesOrderStatusEnum.REVIEWING || status == SalesOrderStatusEnum.REJECTED
                || status == SalesOrderStatusEnum.CANCELLED)
            throw new BusinessException(message);
    }

    /** 发送/重发只允许已审核(4)且无客户回签；已确认/生产中/已发货/已完成等一律硬拒绝。 */
    private void requireSendable(long orderId, Map<String, Object> order) {
        if (receipts.existsForOrder(orderId))
            throw new BusinessException("订单已有客户回签记录，禁止重新发送确认书（撤回/重签另立任务）");
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValue(((Number) order.get("orderStatus")).intValue());
        if (status == SalesOrderStatusEnum.APPROVED) return;
        if (status == SalesOrderStatusEnum.CONFIRMED)
            throw new BusinessException("订单已确认，禁止重新发送确认书（撤回/重签另立任务）");
        if (status == SalesOrderStatusEnum.IN_PRODUCTION)
            throw new BusinessException("订单已进入生产，禁止重新发送确认书（撤回/重签另立任务）");
        if (status == SalesOrderStatusEnum.SHIPPED)
            throw new BusinessException("订单已发货，禁止重新发送确认书（撤回/重签另立任务）");
        if (status == SalesOrderStatusEnum.COMPLETED)
            throw new BusinessException("订单已完成，禁止重新发送确认书（撤回/重签另立任务）");
        throw new BusinessException("订单尚未审核通过或已取消，不能发送确认书");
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

    /** 每次成功发送/重发在 sys_oper_log 追加一条记录；时间、操作人、版本号可查询。 */
    private void auditSend(long orderId, Map<String, Object> result, String action,
                           boolean resend, boolean versionCreated) {
        int versionNo = ((Number) result.get("versionNo")).intValue();
        long documentId = ((Number) result.get("id")).longValue();
        SysOperLog operLog = new SysOperLog();
        operLog.setOperGroupId(org.slf4j.MDC.get(com.jjx.common.filter.CorrelationIdFilter.MDC_KEY));
        operLog.setModule(AUDIT_MODULE);
        operLog.setBusinessType(BusinessType.UPDATE.getCode());
        operLog.setOperUrl("/sales/orders/" + orderId + "/confirmation/documents/send");
        operLog.setBizType(AUDIT_BIZ_TYPE);
        operLog.setBizId(String.valueOf(orderId));
        operLog.setAction(action);
        operLog.setBizStatus(SalesOrderStatusEnum.APPROVED.getLabel());
        String summary = action + " V" + versionNo + (versionCreated ? "（生成新版本）" : "（内容未变化，不生成新版本）");
        operLog.setOperParam(summary);
        ObjectNode detail = json.createObjectNode();
        detail.putArray("changes").add(summary);
        detail.putArray("attachments");
        detail.put("versionNo", versionNo);
        detail.put("documentId", documentId);
        detail.put("resend", resend);
        detail.put("versionCreated", versionCreated);
        operLog.setDetail(detail.toString());
        operLog.setStatus(1);
        operLog.setCreateTime(LocalDateTime.now());
        try {
            operLog.setUserId(SecurityUtils.getUserId());
            operLog.setUsername(SecurityUtils.getUsername());
            operLog.setRealName(SecurityUtils.getRealName());
            operLog.setTenantId(SecurityUtils.getTenantId());
        } catch (Exception ignored) {
        }
        Runnable saveAction = () -> {
            try {
                logSaveService.saveOperLogsInOrder(List.of(operLog));
            } catch (Exception error) {
                log.warn("记录确认书发送审计日志失败: orderId={}, versionNo={}, err={}",
                        orderId, versionNo, error.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    saveAction.run();
                }
            });
        } else {
            saveAction.run();
        }
    }

    private Map<String, Object> latestSentSummary(Map<String, Object> latestSent) {
        if (latestSent == null) return null;
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", latestSent.get("id"));
        summary.put("versionNo", latestSent.get("versionNo"));
        summary.put("sentTime", latestSent.get("sentTime"));
        summary.put("sentBy", latestSent.get("sentBy"));
        return summary;
    }

    private List<Map<String, Object>> sendRecords(long orderId) {
        return query.sendLogs(orderId, AUDIT_MODULE).stream().map(row -> {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("id", row.get("id"));
            record.put("action", row.get("action"));
            String username = Objects.toString(row.get("username"), "");
            String realName = Objects.toString(row.get("realName"), "");
            record.put("operator", username);
            record.put("operatorName", realName.isBlank() ? username : realName);
            record.put("sentTime", row.get("createTime"));
            Integer versionNo = null;
            Long documentId = null;
            boolean resend = false;
            boolean versionCreated = false;
            List<String> changes = List.of();
            Object detailValue = row.get("detail");
            if (detailValue != null && !detailValue.toString().isBlank()) {
                try {
                    JsonNode detail = json.readTree(detailValue.toString());
                    if (detail.hasNonNull("versionNo")) versionNo = detail.get("versionNo").asInt();
                    if (detail.hasNonNull("documentId")) documentId = detail.get("documentId").asLong();
                    resend = detail.path("resend").asBoolean(false);
                    versionCreated = detail.path("versionCreated").asBoolean(false);
                    if (detail.has("changes") && detail.get("changes").isArray()) {
                        List<String> parsed = new ArrayList<>();
                        for (JsonNode change : detail.get("changes")) parsed.add(change.asText());
                        changes = parsed;
                    }
                } catch (Exception ignored) {
                }
            }
            record.put("versionNo", versionNo);
            record.put("documentId", documentId);
            record.put("resend", resend);
            record.put("versionCreated", versionCreated);
            record.put("changes", changes);
            return record;
        }).toList();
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