package com.jjx.product.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.*;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.product.domain.entity.*;
import com.jjx.product.domain.dto.*;
import com.jjx.product.domain.vo.BomCheckIssueVO;
import com.jjx.product.enums.ProductEnums;
import com.jjx.product.mapper.*;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.system.service.ReviewFlowService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 隔离单测：项目校验覆盖提交、整单批准、行审核；不代表运行态验收。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BomProjectRequiredTest {
    @InjectMocks EngineeringBomServiceImpl service;
    @Mock EngineeringBomMapper boms;
    @Mock EngineeringBomItemMapper items;
    @Mock ProductMapper products;
    @Mock InventoryMaterialMapper materials;
    @Mock ProductStandardProcessMapper processes;
    @Mock ReviewFlowService flows;
    @Mock BomSpecificationService specifications;
    EngineeringBom bom;
    EngineeringBomItem row;
    ProductStandardProcess project;

    @BeforeEach void setup() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "bomSpecificationService", specifications);
        bom = new EngineeringBom(); bom.setBomId(1L); bom.setProductId(1L);
        bom.setApproveStatus(ProductEnums.BomStatus.REVIEWING.getValue());
        row = new EngineeringBomItem(); row.setItemId(11L); row.setBomId(1L);
        row.setMaterialId(5L); row.setMaterialName("胶带"); row.setUnit("PCS");
        row.setQuantity(BigDecimal.ONE); row.setModuleQty(BigDecimal.ONE); row.setBaseQty(BigDecimal.ONE);
        row.setReviewStatus(ProductEnums.BomItemReviewStatus.APPROVED.getValue());
        project = new ProductStandardProcess(); project.setProcessId(7L);
        project.setProcessName("贴膜"); project.setIsEnabled(1);
        when(boms.selectById(1L)).thenReturn(bom);
        when(items.selectById(11L)).thenReturn(row);
        when(items.selectList(any())).thenReturn(List.of(row));
        when(items.exists(any())).thenReturn(true);
        when(items.selectCount(any())).thenReturn(0L);
        when(products.selectById(1L)).thenReturn(new Product());
        when(materials.selectById(5L)).thenReturn(new InventoryMaterial());
        when(processes.selectById(7L)).thenReturn(project);
    }
    List<BomCheckIssueVO> projectIssues(boolean approve) {
        return (approve ? service.checkBomForApprove(1L) : service.checkBomForSubmit(1L))
                .stream().filter(issue -> "processId".equals(issue.getField())).toList();
    }
    @Test void emptyOrUnmatchedNameCannotUseCommonFlagToBypassSubmitOrApproval() {
        for (String name : List.of("", "手填未匹配项目")) {
            row.setProcessName(name); row.setIsCommon(true);
            for (boolean approve : List.of(false, true)) {
                var issues = projectIssues(approve);
                assertEquals(1, issues.size());
                assertEquals(11L, issues.getFirst().getItemId());
                assertTrue(issues.getFirst().getMessage().contains("胶带"));
                assertTrue(issues.getFirst().getMessage().contains("未关联项目"));
            }
        }
    }
    @Test void missingDisabledAndNonpositiveIdsAreRejectedAndEnabledProjectPasses() {
        row.setProcessId(0L); assertFalse(projectIssues(false).isEmpty());
        row.setProcessId(99L); assertTrue(projectIssues(true).getFirst().getMessage().contains("不存在"));
        row.setProcessId(7L); project.setIsEnabled(0);
        assertTrue(projectIssues(false).getFirst().getMessage().contains("停用"));
        project.setIsEnabled(1);
        assertTrue(service.checkBomForSubmit(1L).isEmpty());
        assertTrue(service.checkBomForApprove(1L).isEmpty());
    }
    @Test void actualSubmitAndApproveRejectBeforeWritingStatusOrReviewLog() {
        bom.setApproveStatus(ProductEnums.BomStatus.DRAFT.getValue());
        assertTrue(assertThrows(BusinessException.class, () -> service.submitApprove(1L)).getMessage().contains("未关联项目"));
        bom.setApproveStatus(ProductEnums.BomStatus.REVIEWING.getValue());
        UpdateBomStatusDTO dto = new UpdateBomStatusDTO(); dto.setBomId(1L);
        assertTrue(assertThrows(BusinessException.class, () -> service.approve(dto)).getMessage().contains("未关联项目"));
        verify(items, never()).updateById(any(EngineeringBomItem.class));
        verifyNoInteractions(flows);
    }
    @Test void rowApprovalUsesSameProjectValidationAndNeverApprovesInvalidRow() {
        row.setReviewStatus(ProductEnums.BomItemReviewStatus.PENDING.getValue());
        BomItemReviewDTO dto = new BomItemReviewDTO(); dto.setItemId(11L); dto.setAction("APPROVE");
        assertTrue(assertThrows(BusinessException.class, () -> service.reviewItem(dto)).getMessage().contains("未关联项目"));
        row.setProcessId(7L); project.setIsEnabled(0);
        assertTrue(assertThrows(BusinessException.class, () -> service.reviewItem(dto)).getMessage().contains("停用"));
        assertEquals(ProductEnums.BomItemReviewStatus.PENDING.getValue(), row.getReviewStatus());
        verifyNoInteractions(flows);
        project.setIsEnabled(1); service.reviewItem(dto);
        assertEquals(ProductEnums.BomItemReviewStatus.APPROVED.getValue(), row.getReviewStatus());
    }
    @Test void confirmedRemovalSkipsProjectCheckAndNestedRowsNeedNoProject() {
        row.setReviewStatus(ProductEnums.BomItemReviewStatus.PENDING_REMOVE.getValue());
        row.setRemoveConfirmed(true);
        assertTrue(projectIssues(true).isEmpty());
        row.setReviewStatus(ProductEnums.BomItemReviewStatus.APPROVED.getValue());
        row.setParentMaterialId(12L);
        assertTrue(projectIssues(true).isEmpty());
    }
    @Test void subBomRowsNeedNoProject() {
        row.setParentMaterialId(null);
        row.setProcessId(null);
        row.setIsCommon(true);
        when(items.selectCount(any())).thenReturn(1L);
        assertTrue(projectIssues(false).isEmpty());
        assertTrue(projectIssues(true).isEmpty());
    }
}
