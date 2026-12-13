package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.event.EventPublishSupport;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 将一版冻结确认书、客户回签件与逐明细确认事实落在同一事务。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CustomerReceiptService {
    private static final String PERM_VIEW = "sales:order:view";
    private static final String PERM_EDIT = "sales:order:confirmation:receipt:edit";
    private final OrderConfirmationDocumentRepository documentRepository;
    private final OrderConfirmationDocumentQuery documentQuery;
    private final OrderConfirmationDocumentService documents;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationQuery confirmationQuery;
    private final OrderConfirmationRepository confirmationRepository;
    private final CustomerReceiptQuery query;
    private final CustomerReceiptRepository repository;
    private final OrderMapper orders;
    private final EventPublisher eventPublisher;
    private final com.jjx.inventory.service.InventoryAlertService inventoryAlerts;

    public record Request(long documentId, String confirmMethod, String confirmedBy,
                          LocalDateTime confirmedAt, String remark, long attachmentId) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long orderId) {
        StpUtil.checkPermission(PERM_VIEW);
        if (documentQuery.order(orderId) == null) throw new BusinessException("订单不存在");
        return query.list(orderId);
    }

    @Transactional(rollbackFor = Exception.class)
    public long confirm(long orderId, Request request) {
        StpUtil.checkPermission(PERM_EDIT);
        if (request == null || request.documentId() <= 0 || request.attachmentId() <= 0)
            throw new BusinessException("请选择确认书版本并上传客户回签件");
        String method = text(request.confirmMethod(), 100, "客户确认方式");
        String customer = text(request.confirmedBy(), 100, "客户确认人");
        String remark = request.remark() == null ? "" : request.remark().trim();
        if (remark.length() > 1000) throw new BusinessException("备注不能超过1000字");
        if (request.confirmedAt() == null || request.confirmedAt().isAfter(LocalDateTime.now()))
            throw new BusinessException("客户确认时间无效");

        documentRepository.lockOrder(orderId);
        SalesOrder order = orders.selectById(orderId);
        if (order == null || !SalesOrderStatusEnum.APPROVED.getValue().equals(order.getOrderStatus()))
            throw new BusinessException("只有已审核订单可登记客户确认");
        var versions = documentQuery.versions(orderId);
        if (versions.isEmpty() || ((Number) versions.getFirst().get("id")).longValue() != request.documentId())
            throw new BusinessException("只能回签本单最新的确认书版本");
        var document = documents.detail(orderId, request.documentId()); // 同时校验冻结快照 SHA-256
        var summary = confirmations.requireReady(orderId);
        JsonNode items = ((JsonNode) document.get("snapshot")).path("items");
        if (!items.isArray() || items.size() != summary.lines().size())
            throw new BusinessException("确认书与当前订单明细不一致，请重新生成");
        for (int i = 0; i < items.size(); i++) {
            var line = summary.lines().get(i);
            if (line.record() == null || items.get(i).path("itemId").asLong() != line.itemId()
                    || items.get(i).path("confirmationRecordId").asLong() != line.record().id())
                throw new BusinessException("确认结论已变化，请重新生成确认书");
        }
        confirmationRepository.lockAttachment(request.attachmentId());
        var file = confirmationQuery.attachment(request.attachmentId());
        Object deleted = file == null ? null : file.get("deleted");
        boolean active = Boolean.FALSE.equals(deleted) || deleted instanceof Number n && n.intValue() == 0;
        String mime = file == null ? "" : Objects.toString(file.get("fileType"), "");
        if (file == null || !"sales_order_confirmation_document".equals(file.get("bizType"))
                || !(file.get("bizId") instanceof Number id && id.longValue() == request.documentId())
                || !"BOUND".equals(file.get("uploadState"))
                || !active || !(mime.equals("application/pdf") || mime.startsWith("image/"))
                || !Objects.toString(file.get("sha256"), "").matches("[a-fA-F0-9]{64}"))
            throw new BusinessException("客户回签件无效或不属于选中的确认书版本");
        String operator = SecurityUtils.getUsername();
        if (operator == null || operator.isBlank()) throw new BusinessException("无法确认操作人");
        int versionNo = ((Number) document.get("versionNo")).intValue();
        long receiptId = repository.append(orderId, request.documentId(), versionNo, method, customer,
                request.confirmedAt(), remark, request.attachmentId(), file.get("sha256").toString(), operator);
        String evidence = "客户回签 #" + receiptId + "，确认书 V" + versionNo + "，附件 #" + request.attachmentId();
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
        try {
            inventoryAlerts.checkOrderShortage(orderId);
        } catch (Exception error) {
            log.error("订单{}客户回签后齐套检查异常（不影响确认）", orderId, error);
        }
        var payload = EventPublishSupport.payload("order", orderId, order.getOrderNo());
        payload.put("salesOrderId", orderId);
        payload.put("orderNo", order.getOrderNo());
        payload.put("customerName", order.getCustomerName());
        payload.put("orderStatus", SalesOrderStatusEnum.CONFIRMED.getValue());
        EventPublishSupport.fireAfterCommit(eventPublisher, "order.confirmed", payload);
        return receiptId;
    }

    private static String text(String value, int max, String name) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty() || trimmed.length() > max) throw new BusinessException(name + "不能为空或超过" + max + "字");
        return trimmed;
    }
}
