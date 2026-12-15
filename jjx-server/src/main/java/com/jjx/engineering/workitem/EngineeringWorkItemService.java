package com.jjx.engineering.workitem;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 工程任务业务入口（dev-20261213-002）：列表/详情、出图完成、催办、改派、撤回与重开。
 * 规范准备任务的完成由发布事务提交后的复评器自动处理，本服务不提供手工完成入口。
 */
@Service
@RequiredArgsConstructor
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class EngineeringWorkItemService {
    public static final String PERM_VIEW = "engineering:work-item:view";
    public static final String PERM_EDIT = "engineering:work-item:edit";
    public static final String PERM_MANAGE = "engineering:work-item:manage";

    private final EngineeringWorkItemRepository repository;
    private final EngineeringWorkItemQuery query;
    private final EngineeringWorkItemDispatcher dispatcher;
    private final OrderConfirmationService confirmations;
    private final OrderConfirmationQuery confirmationQuery;
    private final NotifyTaskService notifyTaskService;
    private final JdbcTemplate jdbc;

    public PageResult<EngineeringWorkItem.View> page(String status, String type, String keyword, Long assigneeId,
                                                     boolean overdue, int pageNum, int pageSize) {
        StpUtil.checkPermission(PERM_VIEW);
        int safePage = Math.max(1, Math.min(100000, pageNum));
        int safeSize = Math.max(1, Math.min(100, pageSize));
        return query.page(status, type, keyword, assigneeId, overdue, safePage, safeSize);
    }

    public EngineeringWorkItem.View detail(long id) {
        StpUtil.checkPermission(PERM_VIEW);
        return view(id);
    }

    /** 人工发起（确认书工作台/工程补单）：有规范且新出图才派 DRAWING，否则派 SPEC_PREP。 */
    public EngineeringWorkItem.View initiate(long orderId, long itemId) {
        require(StpUtil.hasPermission(PERM_EDIT) || StpUtil.hasPermission("sales:order:approve"),
                "无发起工程任务的权限");
        var summary = confirmations.summary(orderId);
        var line = summary.lines().stream().filter(l -> l.itemId() == itemId).findFirst()
                .orElseThrow(() -> new BusinessException("订单明细归属不符"));
        var basis = line.assessment().basis();
        EngineeringWorkItem.Task task;
        if (!query.publishedSpec(basis.productId(), basis.specVersionId())) {
            task = dispatcher.ensureSpecPrep(basis, user());
        } else {
            require(line.record() != null && line.record().conclusion() == OrderConfirmation.Conclusion.NEW_DRAWING
                    && line.flow() == OrderConfirmation.Flow.WAITING_DRAWING,
                    "只有结论为新出图且尚未齐套的明细才能发出发图任务");
            task = dispatcher.ensureDrawing(line.record(), null, user());
        }
        return view(task.id());
    }

    /** 出图完成：不再强制上传本单确认图（确认图取作业规范版本 ENG_CFM 附件）；仍校验工程基准并关任务。 */
    public EngineeringWorkItem.View complete(long id, Long attachmentId) {
        StpUtil.checkPermission(PERM_EDIT);
        require(attachmentId == null || attachmentId > 0, "确认图附件无效");
        var task = repository.lock(id);
        require(task != null, "工程任务不存在");
        require(task.type() == EngineeringWorkItem.Type.DRAWING, "只有工程出图任务可以完成");
        require(task.status() == EngineeringWorkItem.Status.PENDING, "只有待处理任务可以完成");
        repository.lockOrderItem(task.orderId(), task.orderItemId());
        var demand = query.demand(task.id(), task.orderItemId());
        require(demand != null, "工程任务缺少需求明细");
        var latest = confirmationQuery.latest(task.orderId(), task.orderItemId());
        if (latest == null || number(latest.get("id")) != demand.confirmationRecordId()) {
            repository.close(task.id(), EngineeringWorkItem.Status.INVALID,
                    "确认结论已更新，出图任务失效", user());
            repository.closeDemand(demand.id(), "CONFIRMATION_CHANGED", "确认结论已更新", user());
            return view(task.id());
        }
        OrderConfirmation.Assessment now = confirmations.assessItem(task.orderId(), task.orderItemId());
        if (now.suggestion() == OrderConfirmation.Suggestion.MANUAL_REVIEW
                || !Objects.equals(task.basisHash(), now.basis().fingerprint())
                || !Objects.equals(task.specVersionId(), now.basis().specVersionId())
                || !Objects.equals(task.customerVersion(), now.basis().customerVersion())) {
            repository.close(task.id(), EngineeringWorkItem.Status.INVALID,
                    "工程基准已变化，出图任务失效", user());
            repository.closeDemand(demand.id(), "BASIS_CHANGED", "工程基准已变化", user());
            return view(task.id());
        }
        if (attachmentId != null) {
            // 兼容旧调用：显式上传的工厂确认图仍写旧确认事实；新流程不要求上传。
            confirmations.confirmOrderImage(task.orderId(), task.orderItemId(), demand.confirmationRecordId(), attachmentId);
        }
        repository.complete(task.id(), attachmentId, user());
        repository.closeDemand(demand.id(), "DONE", attachmentId != null
                ? "已上传工厂确认图并回写齐套" : "已完成出图（确认图使用作业规范版本）", user());
        return view(task.id());
    }

    /** 催办：发工程角色并累计次数；已关闭任务不再催办。 */
    public EngineeringWorkItem.View urge(long id) {
        StpUtil.checkPermission(PERM_MANAGE);
        var task = repository.lock(id);
        require(task != null, "工程任务不存在");
        require(task.status() == EngineeringWorkItem.Status.PENDING, "已关闭的工程任务不能催办");
        var view = view(id);
        String title = "工程任务催办：" + Objects.toString(view.productCode(), "") + " "
                + Objects.toString(view.productName(), "");
        StringBuilder content = new StringBuilder("工程任务 #").append(id)
                .append("（").append(task.type().label()).append("）产品 ")
                .append(Objects.toString(view.productCode(), "")).append(" ")
                .append(Objects.toString(view.productName(), ""));
        if (view.expectDate() != null) content.append("，期望时间：").append(view.expectDate());
        if (view.orderNo() != null) content.append("，订单：").append(view.orderNo());
        if (view.assigneeName() != null) content.append("，当前负责人：").append(view.assigneeName());
        NotifyTaskDTO dto = new NotifyTaskDTO();
        dto.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        dto.setContent(content.length() > 2000 ? content.substring(0, 2000) : content.toString());
        dto.setRoleKeys(List.of("engineering:all", "engineering:ops"));
        dto.setBizType("engineering_work_item");
        dto.setBizId(id);
        dto.setPriority("urgent");
        dto.setKanbanModule("biz");
        notifyTaskService.notifyAndCreateTask(dto);
        repository.markUrged(id, user());
        return view(id);
    }

    /** 主管改派：只改责任人，不覆盖任务/需求历史；操作由控制器 @Log 留痕。 */
    public EngineeringWorkItem.View reassign(long id, Long assigneeId, String assigneeName) {
        StpUtil.checkPermission(PERM_MANAGE);
        require(assigneeId != null && assigneeId > 0, "请选择新的责任人");
        var task = repository.lock(id);
        require(task != null, "工程任务不存在");
        var users = jdbc.queryForList("SELECT user_id AS id,COALESCE(NULLIF(nick_name,''),user_name) AS name "
                + "FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'", assigneeId);
        require(!users.isEmpty(), "责任人不存在或已停用");
        String name = assigneeName == null || assigneeName.isBlank()
                ? String.valueOf(users.getFirst().get("name")) : assigneeName.trim();
        repository.reassign(id, assigneeId, name, user());
        return view(id);
    }

    /** 撤回：仅待处理；必须写原因，任务与需求都保留原行。 */
    public EngineeringWorkItem.View withdraw(long id, String reason) {
        StpUtil.checkPermission(PERM_MANAGE);
        String text = text(reason, 500);
        require(!text.isBlank(), "撤回工程任务必须填写原因");
        var task = repository.lock(id);
        require(task != null, "工程任务不存在");
        require(task.status() == EngineeringWorkItem.Status.PENDING, "只有待处理任务可以撤回");
        repository.close(id, EngineeringWorkItem.Status.INVALID, text, user());
        for (var demand : query.demands(id)) {
            if (demand.status() == EngineeringWorkItem.DemandStatus.PENDING)
                repository.closeDemand(demand.id(), "WITHDRAWN", text, user());
        }
        return view(id);
    }

    /** 重开：仅出图任务，按当前确认事实新建，旧任务保留并记 reopen_from_id。 */
    public EngineeringWorkItem.View reopen(long id) {
        StpUtil.checkPermission(PERM_EDIT);
        var old = repository.lock(id);
        require(old != null, "工程任务不存在");
        require(old.type() == EngineeringWorkItem.Type.DRAWING, "只有工程出图任务可以重开");
        require(old.status() != EngineeringWorkItem.Status.PENDING, "待处理任务无需重开");
        var summary = confirmations.summary(old.orderId());
        var line = summary.lines().stream().filter(l -> l.itemId() == old.orderItemId()).findFirst().orElse(null);
        require(line != null && line.record() != null
                && line.record().conclusion() == OrderConfirmation.Conclusion.NEW_DRAWING,
                "当前结论不是新出图，不能重开");
        var created = dispatcher.reopenDrawing(old, line.record(), user());
        return view(created.id());
    }

    private EngineeringWorkItem.View view(long id) {
        var view = query.find(id);
        require(view != null, "工程任务不存在");
        return new EngineeringWorkItem.View(view.id(), view.type(), view.status(), view.productId(),
                view.productCode(), view.productName(), view.orderId(), view.orderNo(), view.orderItemId(),
                view.groupKey(), view.assigneeId(), view.assigneeName(), view.priority(), view.expectDate(),
                view.specVersionId(), view.specVersionNo(), view.attachmentId(), view.urgeCount(),
                view.lastUrgeTime(), view.closeReason(), view.reopenFromId(), view.completeBy(),
                view.completeTime(), view.createBy(), view.createTime(), view.overdue(), view.demandCount(),
                query.demandViews(id));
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
