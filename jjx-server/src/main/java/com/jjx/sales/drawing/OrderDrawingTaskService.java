package com.jjx.sales.drawing;

import cn.dev33.satoken.stp.StpUtil;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.exception.BusinessException;
import com.jjx.notification.domain.dto.NotifyTaskDTO;
import com.jjx.notification.service.NotifyTaskService;
import com.jjx.sales.confirmation.OrderConfirmation;
import com.jjx.sales.confirmation.OrderConfirmationQuery;
import com.jjx.sales.confirmation.OrderConfirmationService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * 工程出图任务业务入口（dev-20261212-016）。
 * 审核结论为新出图的明细在审核通过时派任务；工程人员从任务进入上传工厂图片，
 * 完成时同一个事务调用确认子流程的 confirmOrderImage 回写齐套状态。
 */
@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class OrderDrawingTaskService {
    public static final String PERM_VIEW = "sales:order:confirmation:drawing:view";
    public static final String PERM_EDIT = "sales:order:confirmation:drawing:edit";
    public static final String PERM_MANAGE = "sales:order:confirmation:drawing:manage";

    private final OrderDrawingTaskRepository repository;
    private final OrderDrawingTaskQuery query;
    private final OrderDrawingTaskGenerator generator;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationQuery confirmationQuery;
    private final NotifyTaskService notifyTaskService;

    public PageResult<OrderDrawingTask.View> page(String status, String keyword, Long orderId, int pageNum, int pageSize) {
        StpUtil.checkPermission(PERM_VIEW);
        int safePage = Math.max(1, Math.min(100000, pageNum));
        int safeSize = Math.max(1, Math.min(100, pageSize));
        return query.page(status, keyword, orderId, safePage, safeSize);
    }

    public OrderDrawingTask.View detail(long taskId) {
        StpUtil.checkPermission(PERM_VIEW);
        return view(taskId);
    }

    /** 审核通过时按明细派任务；由订单审核事务调用（外部事务内），失败回滚审核。 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void dispatchForApprovedOrder(long orderId) {
        var summary = confirmations.summary(orderId);
        String operator = user();
        for (var line : summary.lines()) {
            if (line.flow() != OrderConfirmation.Flow.WAITING_DRAWING) continue;
            if (line.record() == null || line.record().conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING) continue;
            repository.lockOrderItem(orderId, line.itemId());
            // 锁内复核最新确认事实，避免与并发改判交错时派错版本。
            var latest = confirmationQuery.latest(orderId, line.itemId());
            if (latest == null || number(latest.get("id")) != line.record().id()) continue;
            if (query.openForItem(line.itemId()) != null) continue;
            generator.create(line.record(), null, operator);
        }
    }

    /** 人工发起（017 确认书工作台/工程补单）：结论必须是新出图且当前未齐套。 */
    public OrderDrawingTask.View initiate(long orderId, long itemId) {
        require(StpUtil.hasPermission(PERM_EDIT) || StpUtil.hasPermission("sales:order:approve"),
                "无发起工程出图任务的权限");
        return createForItem(orderId, itemId, null);
    }

    /** 撤回：仅待出图；必须写明原因，已上传未完成的图不能被静默丢弃。 */
    public OrderDrawingTask.View withdraw(long taskId, String reason) {
        StpUtil.checkPermission(PERM_MANAGE);
        String text = text(reason, 500);
        require(!text.isBlank(), "撤回出图任务必须填写原因");
        var task = repository.lock(taskId);
        require(task != null, "出图任务不存在");
        require(task.status() == OrderDrawingTask.Status.PENDING, "只有待出图的出图任务可以撤回");
        repository.close(taskId, OrderDrawingTask.Status.WITHDRAWN, text, user());
        return view(taskId);
    }

    /** 催办：只发工程角色并累计次数；已关闭任务不再催办。 */
    public OrderDrawingTask.View urge(long taskId) {
        StpUtil.checkPermission(PERM_MANAGE);
        var task = repository.lock(taskId);
        require(task != null, "出图任务不存在");
        require(task.status() == OrderDrawingTask.Status.PENDING, "已出图或已关闭的出图任务不能催办");
        var view = view(taskId);
        String title = "工程出图催办：" + view.orderNo() + " " + Objects.toString(view.productCode(), "");
        StringBuilder content = new StringBuilder("订单 ").append(view.orderNo())
                .append(" 的产品 ").append(Objects.toString(view.productCode(), ""))
                .append(" ").append(Objects.toString(view.productName(), ""))
                .append(" 结论为新出图，请尽快上传工厂确认图并完成。");
        if (view.expectDate() != null) content.append("期望时间：").append(view.expectDate()).append("。");
        if (view.changeDescription() != null && !view.changeDescription().isBlank())
            content.append("变化项：").append(view.changeDescription());
        NotifyTaskDTO dto = new NotifyTaskDTO();
        dto.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        dto.setContent(content.length() > 2000 ? content.substring(0, 2000) : content.toString());
        dto.setRoleKeys(List.of("engineering:all", "engineering:ops"));
        dto.setBizType("sales_order_drawing_task");
        dto.setBizId(taskId);
        dto.setPriority("urgent");
        dto.setKanbanModule("biz");
        notifyTaskService.notifyAndCreateTask(dto);
        repository.markUrged(taskId, user());
        return view(taskId);
    }

    /** 失效/撤回/已出图后重开：以当前确认事实新建一条待出图任务，保留旧任务行。 */
    public OrderDrawingTask.View reopen(long taskId) {
        StpUtil.checkPermission(PERM_EDIT);
        var old = repository.lock(taskId);
        require(old != null, "出图任务不存在");
        require(old.status() != OrderDrawingTask.Status.PENDING, "待出图任务无需重开");
        return createForItem(old.orderId(), old.orderItemId(), old.id());
    }

    /**
     * 完成出图：校验任务/明细/图片归属与工程基准，写确认事实 IMAGE_READY，再关任务。
     * 错单错产品、标准确认图冒用、基准变化都会在这里被拦住。
     */
    public OrderDrawingTask.View complete(long taskId, Long attachmentId) {
        StpUtil.checkPermission(PERM_EDIT);
        require(attachmentId != null && attachmentId > 0, "请先上传工厂确认图");
        var task = repository.lock(taskId);
        require(task != null, "出图任务不存在");
        require(task.status() == OrderDrawingTask.Status.PENDING, "只有待出图的出图任务可以完成");
        repository.lockOrderItem(task.orderId(), task.orderItemId());
        var latest = confirmationQuery.latest(task.orderId(), task.orderItemId());
        if (latest == null || number(latest.get("id")) != task.confirmationRecordId()) {
            // 失效与「完成任务」同一事务：不抛异常回滚失效结果，返回带原因的任务让前端提示重新发起。
            repository.close(taskId, OrderDrawingTask.Status.INVALID, "确认结论已更新，出图任务失效", user());
            return view(taskId);
        }
        OrderConfirmation.Assessment now = confirmations.assessItem(task.orderId(), task.orderItemId());
        if (now.suggestion() == OrderConfirmation.Suggestion.MANUAL_REVIEW
                || !task.basisHash().equals(now.basis().fingerprint())
                || !Objects.equals(now.basis().specVersionId(), task.specVersionId())
                || !task.customerVersion().equals(now.basis().customerVersion())) {
            repository.close(taskId, OrderDrawingTask.Status.INVALID, "工程基准已变化，出图任务失效", user());
            return view(taskId);
        }
        confirmations.confirmOrderImage(task.orderId(), task.orderItemId(), task.confirmationRecordId(), attachmentId);
        repository.complete(taskId, attachmentId, user());
        return view(taskId);
    }

    /** 订单取消时由订单服务调用：不阻断取消，未完成任务置失效并留原因。 */
    public int invalidateForCancelledOrder(long orderId, String reason) {
        return generator.invalidateForOrder(orderId, text(reason, 200), user());
    }

    private OrderDrawingTask.View createForItem(long orderId, long itemId, Long reopenFromTaskId) {
        repository.lockOrderItem(orderId, itemId);
        var summary = confirmations.summary(orderId);
        var line = summary.lines().stream().filter(l -> l.itemId() == itemId).findFirst()
                .orElseThrow(() -> new BusinessException("订单明细归属不符"));
        require(line.record() != null && line.record().conclusion() == OrderConfirmation.Conclusion.NEW_DRAWING,
                "只有结论为新出图的明细才能发出发图任务");
        require(line.flow() == OrderConfirmation.Flow.WAITING_DRAWING, "当前明细已齐套或结论未定，不能发出发图任务");
        long id = generator.create(line.record(), reopenFromTaskId, user());
        return view(id);
    }

    private OrderDrawingTask.View view(long taskId) {
        var view = query.find(taskId);
        require(view != null, "出图任务不存在");
        return view;
    }

    private String user() {
        String name = SecurityUtils.getUsername();
        require(name != null && !name.isBlank(), "无法确认操作人");
        return name;
    }

    private String text(String text, int max) {
        String value = text == null ? "" : text.trim();
        require(value.length() <= max, "文本超长");
        return value;
    }

    private long number(Object value) { return value instanceof Number n ? n.longValue() : 0; }

    private void require(boolean ok, String message) {
        if (!ok) throw new BusinessException(message);
    }
}
