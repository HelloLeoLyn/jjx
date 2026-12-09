package com.jjx.biz.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.biz.domain.entity.BizRequirement;
import com.jjx.biz.domain.entity.BizRequirementApproval;
import com.jjx.biz.domain.entity.BizRequirementItem;
import com.jjx.biz.domain.query.BizRequirementQuery;
import com.jjx.biz.enums.RequirementStatusEnum;
import com.jjx.biz.mapper.BizRequirementApprovalMapper;
import com.jjx.biz.mapper.BizRequirementMapper;
import com.jjx.biz.mapper.BizRequirementItemMapper;
import com.jjx.biz.service.IBizRequirementService;
import com.jjx.biz.service.RequirementSourceQuery;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.exception.BusinessExceptionEnum;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.product.domain.vo.EngineeringRoutingVO;
import com.jjx.product.service.IEngineeringBomService;
import com.jjx.product.service.IEngineeringRoutingService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 业务需求单服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BizRequirementServiceImpl implements IBizRequirementService {


    /** 明细模块与动作（与 biz_requirement_item 注释一致；REPLACE 为 dev-20261208-111 新增） */
    private static final Set<String> ITEM_MODULES = Set.of("BOM", "ROUTING", "FILM", "DRAWING", "SPEC");
    private static final Set<String> ITEM_ACTIONS = Set.of("ADD", "UPDATE", "REMOVE", "REPLACE");

    private final BizRequirementMapper requirementMapper;
    private final BizRequirementApprovalMapper approvalMapper;
    private final BizRequirementItemMapper itemMapper;
    private final RedisSequenceService redisSequenceService;
    private final RequirementSourceQuery requirementSourceQuery;
    private final EventPublisher eventPublisher;
    private final IEngineeringBomService bomService;
    private final IEngineeringRoutingService routingService;

    @Override
    public IPage<BizRequirement> page(BizRequirementQuery query, long pageNum, long pageSize) {
        LambdaQueryWrapper<BizRequirement> wrapper = new LambdaQueryWrapper<>();
        if (query != null) {
            wrapper.like(StringUtils.isNotBlank(query.getRequirementNo()), BizRequirement::getRequirementNo, query.getRequirementNo());
            wrapper.eq(StringUtils.isNotBlank(query.getRequirementType()), BizRequirement::getRequirementType, query.getRequirementType());
            wrapper.eq(query.getRequirementStatus() != null, BizRequirement::getRequirementStatus, query.getRequirementStatus());
            wrapper.like(StringUtils.isNotBlank(query.getTitle()), BizRequirement::getTitle, query.getTitle());
            wrapper.eq(StringUtils.isNotBlank(query.getSource()), BizRequirement::getSource, query.getSource());
            wrapper.eq(StringUtils.isNotBlank(query.getChangeType()), BizRequirement::getChangeType, query.getChangeType());
            wrapper.eq(StringUtils.isNotBlank(query.getBizCategory()), BizRequirement::getBizCategory, query.getBizCategory());
            wrapper.eq(query.getAssigneeId() != null, BizRequirement::getAssigneeId, query.getAssigneeId());
            if (StringUtils.isNotBlank(query.getBizNo())) {
                wrapper.and(w -> w.like(BizRequirement::getBizNo, query.getBizNo())
                        .or().like(BizRequirement::getRequirementNo, query.getBizNo()));
            }
            if (query.getStartDate() != null) {
                wrapper.ge(BizRequirement::getApplyTime, query.getStartDate().atStartOfDay());
            }
            if (query.getEndDate() != null) {
                wrapper.lt(BizRequirement::getApplyTime, query.getEndDate().plusDays(1).atStartOfDay());
            }
        }
        wrapper.orderByDesc(BizRequirement::getRequirementId);
        return requirementMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    public BizRequirement getById(Long requirementId) {
        BizRequirement req = requirementMapper.selectById(requirementId);
        if (req == null) {
            throw new BusinessException("需求单不存在");
        }
        return req;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long create(BizRequirement requirement) {
        if (requirement.getTitle() == null || requirement.getTitle().isBlank()) {
            throw new BusinessException("需求标题不能为空");
        }
        if (StringUtils.isBlank(requirement.getBizType()) || requirement.getBizId() == null) {
            throw new BusinessException("需求来源不能为空（业务类型与业务ID必填）");
        }
        if ("CHANGE".equals(requirement.getRequirementType()) && StringUtils.isBlank(requirement.getBizCategory())) {
            throw new BusinessException("变更类需求请选择变更业务类型");
        }
        Long sourceProductId = resolveSourceProduct(requirement.getBizType(), requirement.getBizId());
        if (sourceProductId != null) {
            if (requirement.getProductId() != null && !sourceProductId.equals(requirement.getProductId())) {
                throw new BusinessException("所选产品与来源单不一致，不能挂到别的产品");
            }
            requirement.setProductId(sourceProductId);
        }
        requirement.setRequirementNo(redisSequenceService.generateBusinessNumberByType(
                "biz_requirement", "RQ", "yyMMdd", 3));
        if (requirement.getRequirementType() == null || requirement.getRequirementType().isBlank()) {
            requirement.setRequirementType("CHANGE");
        }
        if (requirement.getRequirementStatus() == null) {
            requirement.setRequirementStatus(RequirementStatusEnum.DRAFT.getValue());
        }
        if (requirement.getUrgency() == null || requirement.getUrgency().isBlank()) {
            requirement.setUrgency("normal");
        }
        if (requirement.getApplicantId() == null) {
            try {
                requirement.setApplicantId(SecurityUtils.getUserId());
                requirement.setApplicantName(SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
        }
        if (requirement.getApplyTime() == null && !RequirementStatusEnum.DRAFT.getValue().equals(requirement.getRequirementStatus())) {
            requirement.setApplyTime(LocalDateTime.now());
        }
        if (requirement.getCurrentRound() == null) {
            requirement.setCurrentRound(0);
        }
        if (requirement.getAssigneeId() != null && requirement.getAssignTime() == null) {
            requirement.setAssignTime(LocalDateTime.now());
        }
        requirementMapper.insert(requirement);
        return requirement.getRequirementId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(BizRequirement requirement) {
        BizRequirement exist = requirementMapper.selectById(requirement.getRequirementId());
        if (exist == null) {
            throw new BusinessException("需求单不存在");
        }
        // 只有草稿/已驳回可改
        Integer st = exist.getRequirementStatus();
        if (st != null && !Arrays.asList(
                RequirementStatusEnum.DRAFT.getValue(),
                RequirementStatusEnum.REJECTED.getValue()).contains(st)) {
            throw new BusinessException("当前状态不可编辑（仅草稿/已驳回可修改）");
        }
        // 驳回后编辑保存 → 回到草稿（可重新提交进入下一会签轮次）
        if (RequirementStatusEnum.REJECTED.getValue().equals(exist.getRequirementStatus())) {
            requirement.setRequirementStatus(RequirementStatusEnum.DRAFT.getValue());
        }
        if (requirement.getProductId() != null) {
            Long sourceProductId = resolveSourceProduct(exist.getBizType(), exist.getBizId());
            if (sourceProductId != null && !sourceProductId.equals(requirement.getProductId())) {
                throw new BusinessException("所选产品与来源单不一致，不能挂到别的产品");
            }
        }
        requirementMapper.updateById(requirement);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long[] requirementIds) {
        for (Long id : requirementIds) {
            BizRequirement exist = requirementMapper.selectById(id);
            if (exist == null) continue;
            if (!RequirementStatusEnum.DRAFT.getValue().equals(exist.getRequirementStatus())) {
                throw new BusinessException("需求单[" + exist.getRequirementNo() + "]非草稿状态不可删除");
            }
        }
        requirementMapper.deleteBatchIds(Arrays.asList(requirementIds));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submit(Long requirementId) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        if (StringUtils.isBlank(exist.getBizType()) || exist.getBizId() == null) {
            throw new BusinessException("需求单未关联来源，不能提交");
        }
        if (exist.getAssigneeId() == null) {
            throw new BusinessException("需求单未指派，不能提交");
        }
        if ("CHANGE".equals(exist.getRequirementType()) && StringUtils.isBlank(exist.getBizCategory())) {
            throw new BusinessException("变更类需求未选业务类型，不能提交");
        }
        if (!RequirementStatusEnum.DRAFT.getValue().equals(exist.getRequirementStatus())
                && !RequirementStatusEnum.REJECTED.getValue().equals(exist.getRequirementStatus())) {
            throw new BusinessException("仅草稿或已驳回的需求可提交评审");
        }
        if ("CHANGE".equals(exist.getRequirementType())
                && itemMapper.selectCount(new LambdaQueryWrapper<BizRequirementItem>()
                        .eq(BizRequirementItem::getRequirementId, requirementId)) == 0) {
            throw new BusinessException("请先录明细再提交：变更单至少需要一条变更明细，要求不算明细");
        }
        int round = (exist.getCurrentRound() == null ? 0 : exist.getCurrentRound()) + 1;
        BizRequirement upd = new BizRequirement();
        upd.setRequirementId(requirementId);
        upd.setRequirementStatus(RequirementStatusEnum.REVIEWING.getValue());
        upd.setCurrentRound(round);
        upd.setApplyTime(LocalDateTime.now());
        requirementMapper.updateById(upd);
        // 通知四部门会签角色去会签
        fireEvent("biz.requirement.submitted", exist, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BizRequirement signApproval(Long requirementId, boolean approved, String comment) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        if (!RequirementStatusEnum.REVIEWING.getValue().equals(exist.getRequirementStatus())) {
            throw new BusinessException("仅评审中的需求单可审核");
        }
        Long userId = SecurityUtils.getUserId();
        String userName = currentUserName();
        int round = exist.getCurrentRound() == null ? 1 : exist.getCurrentRound();
        // 一人通过即通过（dev-20261208-150）：审批记录只留痕，不再按部门累计
        BizRequirementApproval ap = new BizRequirementApproval();
        ap.setRequirementId(requirementId);
        ap.setRoundNo(round);
        ap.setApprovalRole("APPROVER");
        ap.setApprovalUserId(userId);
        ap.setApprovalUserName(userName);
        ap.setApproveResult(approved ? 1 : 2);
        ap.setComment(comment == null ? null : comment.trim());
        ap.setApproveTime(LocalDateTime.now());
        approvalMapper.insert(ap);

        BizRequirement upd = new BizRequirement();
        upd.setRequirementId(requirementId);
        upd.setReviewerId(userId);
        upd.setReviewerName(userName);
        upd.setReviewTime(LocalDateTime.now());
        String suffix = comment == null || comment.isBlank() ? "" : "：" + comment.trim();
        upd.setReviewRemark((approved ? "审核通过" : "审核驳回") + suffix);
        upd.setRequirementStatus(approved
                ? RequirementStatusEnum.APPROVED.getValue()
                : RequirementStatusEnum.REJECTED.getValue());
        requirementMapper.updateById(upd);
        fireEvent(approved ? "biz.requirement.approved" : "biz.requirement.rejected",
                exist, exist.getApplicantId(), comment);
        return requirementMapper.selectById(requirementId);
    }

    @Override
    public List<BizRequirementApproval> listApprovals(Long requirementId) {
        return approvalMapper.selectList(new LambdaQueryWrapper<BizRequirementApproval>()
                .eq(BizRequirementApproval::getRequirementId, requirementId)
                .orderByDesc(BizRequirementApproval::getRoundNo)
                .orderByAsc(BizRequirementApproval::getApprovalRole));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void startExecute(Long requirementId) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        if (!RequirementStatusEnum.APPROVED.getValue().equals(exist.getRequirementStatus())) {
            throw new BusinessException("仅审核通过的需求单可开始执行");
        }
        BizRequirement upd = new BizRequirement();
        upd.setRequirementId(requirementId);
        upd.setRequirementStatus(RequirementStatusEnum.EXECUTING.getValue());
        upd.setExecuteBy(currentUserName());
        upd.setExecuteTime(LocalDateTime.now());
        requirementMapper.updateById(upd);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markEffective(Long requirementId) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        if (!RequirementStatusEnum.EXECUTING.getValue().equals(exist.getRequirementStatus())) {
            throw new BusinessException("仅执行中的需求单可置为已生效");
        }
        BizRequirement upd = new BizRequirement();
        upd.setRequirementId(requirementId);
        upd.setRequirementStatus(RequirementStatusEnum.EFFECTIVE.getValue());
        requirementMapper.updateById(upd);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void closeRequirement(Long requirementId, String result) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        boolean closable = RequirementStatusEnum.EXECUTING.getValue().equals(exist.getRequirementStatus())
                || RequirementStatusEnum.EFFECTIVE.getValue().equals(exist.getRequirementStatus());
        if (!closable) {
            throw new BusinessException("仅执行中/已生效的需求单可关闭");
        }
        BizRequirement upd = new BizRequirement();
        upd.setRequirementId(requirementId);
        upd.setRequirementStatus(RequirementStatusEnum.CLOSED.getValue());
        upd.setExecuteResult(result == null || result.isBlank() ? null : result.trim());
        upd.setCloseTime(LocalDateTime.now());
        requirementMapper.updateById(upd);
    }

    private Long resolveSourceProduct(String bizType, Long bizId) {
        try {
            return requirementSourceQuery.resolveProductId(bizType, bizId);
        } catch (Exception e) {
            log.warn("需求单来源产品解析失败: bizType={}, bizId={}, err={}", bizType, bizId, e.getMessage());
            return null;
        }
    }

    private String currentUserName() {
        try {
            String name = SecurityUtils.getRealName();
            if (name == null || name.isBlank()) {
                name = SecurityUtils.getUsername();
            }
            return name;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public List<BizRequirementItem> listItems(Long requirementId) {
        if (requirementId == null) return new ArrayList<>();
        return itemMapper.selectList(new LambdaQueryWrapper<BizRequirementItem>()
                .eq(BizRequirementItem::getRequirementId, requirementId)
                .orderByAsc(BizRequirementItem::getSortOrder)
                .orderByAsc(BizRequirementItem::getItemId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveItems(Long requirementId, List<BizRequirementItem> items) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        Integer st = exist.getRequirementStatus();
        boolean supplement = RequirementStatusEnum.REVIEWING.getValue().equals(st);
        if (supplement) {
            Long userId = SecurityUtils.getUserId();
            if (userId == null || !userId.equals(exist.getAssigneeId())) {
                throw new BusinessException(BusinessExceptionEnum.NO_PERMISSION, "评审中仅指派人可补录明细");
            }
        } else if (!RequirementStatusEnum.DRAFT.getValue().equals(st)
                && !RequirementStatusEnum.REJECTED.getValue().equals(st)) {
            throw new BusinessException("仅草稿/已驳回可编辑明细；评审中仅指派人可补录");
        }
        // 先验证整批数据；评审中只追加，保留已有明细及其创建人。
        if (items != null) {
            for (BizRequirementItem row : items) {
                if (row == null) continue;
                if (supplement && row.getItemId() != null) {
                    throw new BusinessException("评审中仅可补录新明细，不能修改已录明细");
                }
                if (row.getModule() == null || !ITEM_MODULES.contains(row.getModule())) {
                    throw new BusinessException("变更模块无效（BOM/ROUTING/FILM/DRAWING/SPEC）");
                }
                if (row.getAction() == null || !ITEM_ACTIONS.contains(row.getAction())) {
                    throw new BusinessException("变更动作无效（ADD/UPDATE/REMOVE/REPLACE）");
                }
            }
        }
        int sort = 0;
        if (supplement) {
            sort = Math.toIntExact(itemMapper.selectCount(new LambdaQueryWrapper<BizRequirementItem>()
                    .eq(BizRequirementItem::getRequirementId, requirementId)));
        } else {
            itemMapper.delete(new LambdaQueryWrapper<BizRequirementItem>()
                    .eq(BizRequirementItem::getRequirementId, requirementId));
        }
        if (items == null || items.isEmpty()) return;
        String user = currentUserName();
        for (BizRequirementItem row : items) {
            if (row == null) continue;
            row.setItemId(null);
            row.setRequirementId(requirementId);
            row.setSortOrder(sort++);
            row.setCreateBy(user);
            itemMapper.insert(row);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> upgradeRelated(Long requirementId, String newVersion) {
        BizRequirement exist = requirementMapper.selectById(requirementId);
        if (exist == null) throw new BusinessException("需求单不存在");
        if (!"CHANGE".equals(exist.getRequirementType())) {
            throw new BusinessException("仅变更类型需求可执行升版");
        }
        Integer st = exist.getRequirementStatus();
        boolean canUpgrade = st != null && (RequirementStatusEnum.APPROVED.getValue().equals(st)
                || RequirementStatusEnum.EXECUTING.getValue().equals(st));
        if (!canUpgrade) {
            throw new BusinessException("仅已通过/执行中的变更需求可升版");
        }
        if (newVersion == null || newVersion.isBlank()) {
            throw new BusinessException("新版本号不能为空");
        }
        if (!"product".equals(exist.getBizType()) || exist.getBizId() == null) {
            throw new BusinessException("该变更未关联产品，无法自动升版（请在变更单上关联产品）");
        }
        Long productId = exist.getBizId();
        List<String> logs = new ArrayList<>();
        // BOM 升版（新版本 DRAFT + isCurrent=false，待工程编辑/审批/切换）
        try {
            EngineeringBom curBom = bomService.getDefaultBomByProductId(productId);
            if (curBom != null) {
                bomService.copyAsNewVersion(curBom.getBomId(), newVersion);
                logs.add("BOM【" + curBom.getBomCode() + "】已升版为 " + newVersion + "（新版本待编辑提交审批）");
            } else {
                logs.add("产品无当前生效 BOM，已跳过");
            }
        } catch (Exception e) {
            logs.add("BOM 升版失败：" + e.getMessage());
        }
        // 工艺路线升版
        try {
            EngineeringRoutingVO curRt = routingService.getCurrentByProductId(productId);
            if (curRt != null) {
                routingService.copyAsNewVersion(curRt.getRoutingId(), newVersion);
                logs.add("工艺路线【" + curRt.getRoutingCode() + "】已升版为 " + newVersion + "（新版本待编辑提交审批）");
            } else {
                logs.add("产品无当前生效工艺路线，已跳过");
            }
        } catch (Exception e) {
            logs.add("工艺路线升版失败：" + e.getMessage());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requirementNo", exist.getRequirementNo());
        result.put("newVersion", newVersion);
        result.put("logs", logs);
        return result;
    }

    /**
     * 手动发布事件：通知由 sys_event_config 控制；receiverId 非空时直接发给该用户（如申请人）
     */
    private void fireEvent(String eventCode, BizRequirement req, Long receiverId, String remark) {
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("bizId", req.getRequirementId());
            payload.put("bizType", "biz_requirement");
            payload.put("requirementNo", req.getRequirementNo());
            payload.put("title", req.getTitle());
            if (receiverId != null) {
                payload.put("receiverId", receiverId);
            }
            if (remark != null) {
                payload.put("remark", remark);
            }
            try {
                payload.put("triggerUserId", SecurityUtils.getUserId());
            } catch (Exception ignored) {
            }
            eventPublisher.fire(eventCode, payload);
        } catch (Exception e) {
            log.error("需求单事件发布失败: event={}, reqId={}, err={}", eventCode, req.getRequirementId(), e.getMessage());
        }
    }
}
