package com.jjx.biz.service.impl;

import com.jjx.biz.domain.entity.BizRequirement;
import com.jjx.biz.domain.entity.BizRequirementItem;
import com.jjx.biz.enums.RequirementStatusEnum;
import com.jjx.biz.mapper.BizRequirementApprovalMapper;
import com.jjx.biz.mapper.BizRequirementItemMapper;
import com.jjx.biz.mapper.BizRequirementMapper;
import com.jjx.biz.service.RequirementSourceQuery;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.product.service.IEngineeringBomService;
import com.jjx.product.service.IEngineeringRoutingService;
import com.jjx.system.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 需求单新口径（dev-20261208-111）：来源必填、指派必填、7 已生效状态流转。
 */
@ExtendWith(MockitoExtension.class)
class BizRequirementServiceTest {

    @Mock BizRequirementMapper requirementMapper;
    @Mock BizRequirementApprovalMapper approvalMapper;
    @Mock SysUserRoleMapper userRoleMapper;
    @Mock BizRequirementItemMapper itemMapper;
    @Mock RedisSequenceService redisSequenceService;
    @Mock RequirementSourceQuery requirementSourceQuery;
    @Mock EventPublisher eventPublisher;
    @Mock IEngineeringBomService bomService;
    @Mock IEngineeringRoutingService routingService;

    @InjectMocks BizRequirementServiceImpl service;

    private BizRequirement requirement(Integer status, Long assigneeId) {
        BizRequirement row = new BizRequirement();
        row.setRequirementId(7L);
        row.setRequirementNo("RQ-261208-001");
        row.setTitle("测试需求");
        row.setRequirementType("CHANGE");
        row.setBizType("product");
        row.setBizId(100L);
        row.setBizNo("P-2612-001");
        row.setBizCategory("SPEC");
        row.setAssigneeId(assigneeId);
        row.setRequirementStatus(status);
        row.setCurrentRound(0);
        return row;
    }

    private BizRequirement capturedUpdate() {
        ArgumentCaptor<BizRequirement> captor = ArgumentCaptor.forClass(BizRequirement.class);
        verify(requirementMapper).updateById(captor.capture());
        return captor.getValue();
    }

    @Test
    void statusSevenIsEffectiveAfterExecuting() {
        assertEquals(Integer.valueOf(7), RequirementStatusEnum.EFFECTIVE.getValue());
        assertEquals("已生效", RequirementStatusEnum.EFFECTIVE.getLabel());
        assertEquals(RequirementStatusEnum.EFFECTIVE, RequirementStatusEnum.getByValue(7));
        assertEquals(Integer.valueOf(4), RequirementStatusEnum.EXECUTING.getValue());
        assertEquals(Integer.valueOf(5), RequirementStatusEnum.CLOSED.getValue());
    }

    @Test
    void createRejectsRequirementWithoutSource() {
        BizRequirement row = requirement(null, 9L);
        row.setBizId(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(row));
        assertTrue(ex.getMessage().contains("来源"));
        verify(requirementMapper, never()).insert(any(BizRequirement.class));
    }

    @Test
    void createRejectsBlankSourceType() {
        BizRequirement row = requirement(null, 9L);
        row.setBizType(" ");

        assertThrows(BusinessException.class, () -> service.create(row));
        verify(requirementMapper, never()).insert(any(BizRequirement.class));
    }

    @Test
    void createPersistsAssigneeAndStampsAssignTime() {
        when(redisSequenceService.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("RQ-261208-001");
        BizRequirement row = requirement(null, 9L);
        row.setAssigneeName("张三");
        row.setApplicantId(1L);
        row.setRequirementId(101L);

        Long id = service.create(row);

        assertEquals(Long.valueOf(101L), id);
        assertNotNull(row.getAssignTime());
        verify(requirementMapper).insert(row);
    }

    @Test
    void submitRejectsUnassignedRequirement() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.DRAFT.getValue(), null));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.submit(7L));
        assertTrue(ex.getMessage().contains("未指派"));
        verify(requirementMapper, never()).updateById(any(BizRequirement.class));
    }

    @Test
    void submitRejectsRequirementWithoutSource() {
        BizRequirement row = requirement(RequirementStatusEnum.DRAFT.getValue(), 9L);
        row.setBizType(null);
        when(requirementMapper.selectById(7L)).thenReturn(row);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.submit(7L));
        assertTrue(ex.getMessage().contains("来源"));
        verify(requirementMapper, never()).updateById(any(BizRequirement.class));
    }

    @Test
    void submitMovesAssignedDraftToReviewing() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.DRAFT.getValue(), 9L));

        service.submit(7L);

        BizRequirement update = capturedUpdate();
        assertEquals(RequirementStatusEnum.REVIEWING.getValue(), update.getRequirementStatus());
        assertEquals(Integer.valueOf(1), update.getCurrentRound());
        assertNotNull(update.getApplyTime());
    }

    @Test
    void markEffectiveMovesExecutingToEffective() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.EXECUTING.getValue(), 9L));

        service.markEffective(7L);

        BizRequirement update = capturedUpdate();
        assertEquals(RequirementStatusEnum.EFFECTIVE.getValue(), update.getRequirementStatus());
    }

    @Test
    void markEffectiveRejectsNonExecutingStatus() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.APPROVED.getValue(), 9L));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.markEffective(7L));
        assertTrue(ex.getMessage().contains("执行中"));
        verify(requirementMapper, never()).updateById(any(BizRequirement.class));
    }

    @Test
    void closeAcceptsEffectiveRequirement() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.EFFECTIVE.getValue(), 9L));

        service.closeRequirement(7L, "已落地");

        BizRequirement update = capturedUpdate();
        assertEquals(RequirementStatusEnum.CLOSED.getValue(), update.getRequirementStatus());
        assertEquals("已落地", update.getExecuteResult());
        assertNotNull(update.getCloseTime());
    }

    @Test
    void closeStillAcceptsExecutingRequirement() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.EXECUTING.getValue(), 9L));

        service.closeRequirement(7L, null);

        assertEquals(RequirementStatusEnum.CLOSED.getValue(), capturedUpdate().getRequirementStatus());
    }

    @Test
    void closeRejectsApprovedRequirement() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.APPROVED.getValue(), 9L));

        assertThrows(BusinessException.class, () -> service.closeRequirement(7L, "x"));
        verify(requirementMapper, never()).updateById(any(BizRequirement.class));
    }

    @Test
    void createResolvesProductFromSourceWhenMissing() {
        when(redisSequenceService.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("RQ-261209-001");
        when(requirementSourceQuery.resolveProductId("product", 100L)).thenReturn(55L);
        BizRequirement row = requirement(null, 9L);
        row.setApplicantId(1L);
        row.setRequirementId(102L);

        service.create(row);

        assertEquals(Long.valueOf(55L), row.getProductId());
        verify(requirementSourceQuery).resolveProductId("product", 100L);
    }

    @Test
    void createKeepsManualProductWhenSourceHasNoUniqueProduct() {
        when(redisSequenceService.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("RQ-261209-002");
        when(requirementSourceQuery.resolveProductId("product", 100L)).thenReturn(null);
        BizRequirement row = requirement(null, 9L);
        row.setProductId(66L);
        row.setApplicantId(1L);
        row.setRequirementId(103L);

        service.create(row);

        assertEquals(Long.valueOf(66L), row.getProductId());
        verify(requirementSourceQuery).resolveProductId("product", 100L);
    }

    @Test
    void createRejectsProductThatDiffersFromSource() {
        when(requirementSourceQuery.resolveProductId("product", 100L)).thenReturn(55L);
        BizRequirement row = requirement(null, 9L);
        row.setProductId(66L);
        row.setApplicantId(1L);
        row.setRequirementId(104L);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(row));
        assertTrue(ex.getMessage().contains("来源单"));
        verify(requirementMapper, never()).insert(any(BizRequirement.class));
    }

    @Test
    void updateRejectsProductThatDiffersFromSource() {
        when(requirementMapper.selectById(7L)).thenReturn(requirement(RequirementStatusEnum.DRAFT.getValue(), 9L));
        when(requirementSourceQuery.resolveProductId("product", 100L)).thenReturn(55L);
        BizRequirement update = requirement(RequirementStatusEnum.DRAFT.getValue(), 9L);
        update.setProductId(66L);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.update(update));
        assertTrue(ex.getMessage().contains("来源单"));
        verify(requirementMapper, never()).updateById(any(BizRequirement.class));
    }

    @Test
    void itemCarriesOldValueAndReplaceTarget() {
        BizRequirementItem item = new BizRequirementItem();
        item.setOldValue("V1");
        item.setReplaceTargetId(88L);

        assertEquals("V1", item.getOldValue());
        assertEquals(Long.valueOf(88L), item.getReplaceTargetId());
    }
}
