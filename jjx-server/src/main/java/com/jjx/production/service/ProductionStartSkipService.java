package com.jjx.production.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.ProductionStartSkipDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.domain.entity.ProductionStartSkip;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.mapper.ProductionStartSkipMapper;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.service.impl.ProductionOrderStartTransactionService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.jjx.production.enums.ProductionStartSkipStatusEnum.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/** 开工跳过前置条件审核（任务码 dev-20261219-024）：申请、审核、逐项通过后在同一事务内自动开工。 */
@Service
@RequiredArgsConstructor
public class ProductionStartSkipService {
    private final ProductionStartSkipMapper mapper;
    private final ProductionOrderMapper orderMapper;
    private final ObjectProvider<PrintKitGuard> kitGuard;
    private final ProductionOrderStartTransactionService startTransaction;

    @Transactional(rollbackFor = Exception.class)
    public ProductionStartSkip apply(Long orderId, ProductionStartSkipDTO.Apply input) {
        if (input == null) throw new BusinessException("跳过申请内容不能为空");
        String code = checkCode(input.checkCode());
        String reason = reason(input.reason());
        ProductionOrder order = orderMapper.selectForUpdate(orderId);
        if (order == null) throw new BusinessException("生产工单不存在: " + orderId);
        requireStartable(order);
        if (failed(code, orderId) == null)
            throw new BusinessException("该开工条件当前已通过，无需申请跳过");
        var active = mapper.activeForUpdate(orderId);
        if (active.stream().anyMatch(item -> code.equals(item.getCheckCode()) && APPROVED.matches(item.getStatus())))
            throw new BusinessException("该条件已有通过的跳过记录，不能重复申请");
        if (active.stream().anyMatch(item -> code.equals(item.getCheckCode()) && PENDING.matches(item.getStatus())))
            throw new BusinessException("该条件已有待审核的跳过申请，请等待审核");
        ProductionStartSkip row = new ProductionStartSkip();
        row.setOrderId(orderId);
        row.setCheckCode(code);
        row.setReason(reason);
        row.setStatus(PENDING.getValue());
        row.setApplicantId(SecurityUtils.getUserId());
        row.setApplicantName(SecurityUtils.getUsername());
        row.setApplyTime(LocalDateTime.now());
        mapper.insert(row);
        return mapper.selectById(row.getSkipId());
    }

    public List<ProductionStartSkip> list(Long orderId) {
        return mapper.listByOrder(orderId);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean approve(Long skipId, ProductionStartSkipDTO.Review input) {
        ProductionStartSkip probe = mapper.selectById(skipId);
        if (probe == null) throw new BusinessException("跳过申请不存在: " + skipId);
        ProductionOrder order = orderMapper.selectForUpdate(probe.getOrderId());
        ProductionStartSkip row = mapper.selectForUpdate(skipId);
        if (row == null) throw new BusinessException("跳过申请不存在: " + skipId);
        if (order == null) throw new BusinessException("生产工单不存在: " + row.getOrderId());
        if (!PENDING.matches(row.getStatus()))
            throw new BusinessException("该跳过申请已处理，请刷新");
        requireStartable(order);
        String remark = input == null || input.remark() == null ? "" : input.remark().trim();
        if (remark.length() > 500) throw new BusinessException("审核意见最多500字");
        row.setStatus(APPROVED.getValue());
        row.setApproverId(SecurityUtils.getUserId());
        row.setApproverName(SecurityUtils.getUsername());
        row.setApproveTime(LocalDateTime.now());
        row.setApproveRemark(remark);
        if (mapper.updateById(row) != 1) throw new BusinessException("审核记录已变化，请刷新");
        var active = mapper.activeForUpdate(row.getOrderId());
        // 已提交的多项申请必须全部处理，不能因其中一项资源恢复就跳过其审核。
        if (active.stream().anyMatch(item -> PENDING.matches(item.getStatus()))) return false;
        // 所有当前未通过的网版/刀模项都必须有已通过记录，才自动开工；否则等其余项审核。
        var guard = kitGuard.getIfAvailable();
        if (guard != null) {
            for (var failed : guard.failedForStart(row.getOrderId())) {
                if (active.stream().noneMatch(item -> failed.code().equals(item.getCheckCode())
                        && APPROVED.matches(item.getStatus()))) return false;
            }
        }
        // 同一事务内开工：失败则连同本次审核通过一起回滚。
        return startTransaction.startOrderInCurrentTransaction(row.getOrderId(),
                com.jjx.production.domain.dto.ProductionStartDTO.empty());
    }

    @Transactional(rollbackFor = Exception.class)
    public void reject(Long skipId, ProductionStartSkipDTO.Review input) {
        ProductionStartSkip probe = mapper.selectById(skipId);
        if (probe == null) throw new BusinessException("跳过申请不存在: " + skipId);
        ProductionOrder order = orderMapper.selectForUpdate(probe.getOrderId());
        ProductionStartSkip row = mapper.selectForUpdate(skipId);
        if (row == null) throw new BusinessException("跳过申请不存在: " + skipId);
        if (order == null) throw new BusinessException("生产工单不存在: " + row.getOrderId());
        if (!PENDING.matches(row.getStatus()))
            throw new BusinessException("该跳过申请已处理，请刷新");
        String remark = input == null || input.remark() == null ? "" : input.remark().trim();
        if (remark.isEmpty()) throw new BusinessException("驳回必须填写原因");
        if (remark.length() > 500) throw new BusinessException("审核意见最多500字");
        row.setStatus(REJECTED.getValue());
        row.setApproverId(SecurityUtils.getUserId());
        row.setApproverName(SecurityUtils.getUsername());
        row.setApproveTime(LocalDateTime.now());
        row.setApproveRemark(remark);
        if (mapper.updateById(row) != 1) throw new BusinessException("审核记录已变化，请刷新");
    }

    private String checkCode(String raw) {
        String code = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!"SCREEN".equals(code) && !"DIE".equals(code))
            throw new BusinessException("仅网版(SCREEN)/刀模(DIE)可以申请跳过");
        return code;
    }

    private String reason(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) throw new BusinessException("请填写跳过原因");
        if (value.length() > 500) throw new BusinessException("跳过原因最多500字");
        return value;
    }

    private void requireStartable(ProductionOrder order) {
        Integer status = order.getOrderStatus();
        if (!ProductionOrderStatusEnum.APPROVED.getValue().equals(status)
                && !ProductionOrderStatusEnum.PLANNED.getValue().equals(status))
            throw new BusinessException("工单状态不允许申请/审核开工跳过，请刷新列表");
    }

    private PrintKitGuard.StartSkipCheck failed(String code, Long orderId) {
        var guard = kitGuard.getIfAvailable();
        if (guard == null) return null;
        return guard.failedForStart(orderId).stream()
                .filter(item -> code.equals(item.code())).findFirst().orElse(null);
    }
}
