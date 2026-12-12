package com.jjx.system.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.dto.AttachmentTypeDTO;
import com.jjx.system.domain.entity.SysAttachmentType;
import com.jjx.system.domain.entity.SysAttachmentTypeSource;
import com.jjx.system.domain.vo.AttachmentTypeNodeVO;
import com.jjx.system.mapper.SysAttachmentTypeMapper;
import com.jjx.system.mapper.SysAttachmentTypeSourceMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 附件类型树服务（dev-20261204-014）：存储由字典 ext_data 改为自引用树 + 来源关联表后的
 * 校验规则与维护护栏。锁住两条底线：错配不能存进去；被历史引用的类型不能删。
 */
class AttachmentDocumentTypeServiceTest {

    private final SysAttachmentTypeMapper typeMapper = mock(SysAttachmentTypeMapper.class);
    private final SysAttachmentTypeSourceMapper sourceMapper = mock(SysAttachmentTypeSourceMapper.class);
    private final AttachmentDocumentTypeService service = new AttachmentDocumentTypeService(typeMapper, sourceMapper);

    @Test
    void blankTypeIsOrdinaryAttachmentAndAlwaysSupported() {
        assertTrue(service.supports(null, "sales_order"));
        assertTrue(service.supports("  ", "sales_order"));
    }

    @Test
    void unknownTypeIsRejected() {
        when(typeMapper.selectOne(any())).thenReturn(null);
        var error = assertThrows(BusinessException.class, () -> service.validate("NOPE", "product"));
        assertEquals("资料类型不存在或已停用", error.getMessage());
        assertFalse(service.supports("NOPE", "product"));
    }

    @Test
    void categoryRowCannotBeUsedAsDocumentType() {
        when(typeMapper.selectOne(any())).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        var error = assertThrows(BusinessException.class, () -> service.validate("CUSTOMER_DOC", "product"));
        assertEquals("资料类型必须配置parent及sources", error.getMessage());
    }

    @Test
    void disabledParentCategoryBlocksUse() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 0));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(2L, "product")));
        var error = assertThrows(BusinessException.class, () -> service.validate("CUSTOMER_DRAWING", "product"));
        assertEquals("一级资料分类不存在或已停用", error.getMessage());
    }

    @Test
    void emptySourcesIsRejected() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        when(sourceMapper.selectList(any())).thenReturn(List.of());
        var error = assertThrows(BusinessException.class, () -> service.validate("CUSTOMER_DRAWING", "product"));
        assertEquals("资料类型必须配置parent及sources", error.getMessage());
    }

    @Test
    void sourceOutsideWhitelistIsRejected() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(2L, "made_up_source")));
        var error = assertThrows(BusinessException.class, () -> service.validate("CUSTOMER_DRAWING", "product"));
        assertTrue(error.getMessage().contains("白名单"));
    }

    @Test
    void quotationOnlyEvidenceIsNotSupportedForSalesOrder() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "T", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "BUSINESS_DOC", 1));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(2L, "quotation")));
        assertFalse(service.supports("T", "sales_order"));
        assertTrue(service.supports("T", "quotation"));
        var error = assertThrows(BusinessException.class, () -> service.validate("T", "sales_order"));
        assertEquals("资料类型不适用于当前来源", error.getMessage());
    }

    @Test
    void salesOrderOnlySupportsCustomerAndBusinessCategories() {
        when(typeMapper.selectOne(any())).thenReturn(type(3L, 2L, "QUALITY_REPORT", 1));
        when(typeMapper.selectById(2L)).thenReturn(type(2L, 1L, "QUALITY_GROUP", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "QUALITY_DOC", 1));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(3L, "sales_order")));

        assertFalse(service.supports("QUALITY_REPORT", "sales_order"));
        var error = assertThrows(BusinessException.class,
                () -> service.validate("QUALITY_REPORT", "sales_order"));
        assertEquals("销售订单附件类型仅支持客户资料和商务资料", error.getMessage());
    }

    @Test
    void salesOrderSupportsDescendantsOfBusinessCategory() {
        when(typeMapper.selectOne(any())).thenReturn(type(3L, 2L, "CONTRACT_SIGNED", 1));
        when(typeMapper.selectById(2L)).thenReturn(type(2L, 1L, "CONTRACT_GROUP", 1));
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "BUSINESS_DOC", 1));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(3L, "sales_order")));

        assertTrue(service.supports("CONTRACT_SIGNED", "sales_order"));
        service.validate("CONTRACT_SIGNED", "sales_order");
    }

    @Test
    void createRejectsTypeWithoutSources() {
        when(typeMapper.selectOne(any())).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("CUSTOMER_DOC");
        dto.setCode("CUSTOMER_DRAWING");
        dto.setName("客户图纸");
        dto.setSources(List.of());
        var error = assertThrows(BusinessException.class, () -> service.create(dto));
        assertEquals("类型至少选择一个可用来源", error.getMessage());
        verify(typeMapper, never()).insert(any(SysAttachmentType.class));
    }

    @Test
    void createRejectsSourceOutsideWhitelist() {
        when(typeMapper.selectOne(any())).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("CUSTOMER_DOC");
        dto.setCode("CUSTOMER_DRAWING");
        dto.setName("客户图纸");
        dto.setSources(List.of("made_up_source"));
        var error = assertThrows(BusinessException.class, () -> service.create(dto));
        assertTrue(error.getMessage().contains("白名单"));
    }

    @Test
    void createAllowsThirdLevelUnderGroup() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "ENG_PNL", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("ENG_PNL");
        dto.setCode("ENG_PNL_FV2");
        dto.setName("三级");
        dto.setSources(List.of("work_spec"));
        service.create(dto);
        verify(typeMapper).insert(org.mockito.ArgumentMatchers.<SysAttachmentType>argThat(
                row -> Long.valueOf(2L).equals(row.getParentId())));
    }

    @Test
    void updateRejectsMovingUnderOwnSubtree() {
        when(typeMapper.selectById(2L)).thenReturn(type(2L, 1L, "ENG_PNL", 1));
        when(typeMapper.selectById(3L)).thenReturn(type(3L, 2L, "ENG_PNL_FV", 1));
        when(typeMapper.selectOne(any())).thenReturn(type(3L, 2L, "ENG_PNL_FV", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("ENG_PNL_FV");
        dto.setName("面板");
        dto.setSources(List.of("work_spec"));
        var error = assertThrows(BusinessException.class, () -> service.update(2L, dto));
        assertTrue(error.getMessage().contains("自己或下级"));
    }

    @Test
    void updateRejectsCodeChange() {
        when(typeMapper.selectById(2L)).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        var dto = new AttachmentTypeDTO();
        dto.setCode("RENAMED");
        dto.setName("客户图纸");
        var error = assertThrows(BusinessException.class, () -> service.update(2L, dto));
        assertTrue(error.getMessage().contains("编码不可修改"));
    }

    @Test
    void deleteRejectsReferencedType() {
        when(typeMapper.selectById(2L)).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        when(typeMapper.selectCount(any())).thenReturn(0L);
        when(typeMapper.countReferences("CUSTOMER_DRAWING")).thenReturn(4955);
        var error = assertThrows(BusinessException.class, () -> service.delete(2L));
        assertTrue(error.getMessage().contains("已被附件引用"));
        verify(typeMapper, never()).deleteById(2L);
    }

    @Test
    void deleteRejectsCategoryWithChildren() {
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        when(typeMapper.selectCount(any())).thenReturn(3L);
        var error = assertThrows(BusinessException.class, () -> service.delete(1L));
        assertTrue(error.getMessage().contains("还有下级类型"));
    }

    @Test
    void disablingCategoryWithActiveChildrenIsRejected() {
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        when(typeMapper.selectCount(any())).thenReturn(2L);
        var error = assertThrows(BusinessException.class, () -> service.changeStatus(1L, 0));
        assertTrue(error.getMessage().contains("启用的下级类型"));
    }

    @Test
    void treeGroupsTypesRecursivelyUnderCategories() {
        var category = type(1L, null, "ENGINEERING_DOC", 1);
        category.setTypeName("工程技术资料");
        var group = type(2L, 1L, "ENG_PNL", 1);
        group.setTypeName("面板");
        var leaf = type(3L, 2L, "ENG_PNL_FV", 1);
        leaf.setTypeName("正视图·面板");
        leaf.setCategoryName("面板");
        leaf.setSubTypeName("正视图");
        var second = type(4L, 1L, "ENG_STR", 1);
        second.setTypeName("结构图");
        when(typeMapper.selectList(any())).thenReturn(List.of(category, group, leaf, second));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(3L, "work_spec")));
        List<AttachmentTypeNodeVO> tree = service.tree();
        assertEquals(1, tree.size());
        assertEquals("ENGINEERING_DOC", tree.get(0).code());
        assertEquals(2, tree.get(0).children().size());
        var groupNode = tree.get(0).children().get(0);
        assertEquals("ENG_PNL", groupNode.code());
        assertEquals(1, groupNode.children().size());
        var leafNode = groupNode.children().get(0);
        assertEquals("ENG_PNL_FV", leafNode.code());
        assertEquals("ENG_PNL", leafNode.parentCode());
        assertEquals("面板", leafNode.categoryName());
        assertEquals("正视图", leafNode.subTypeName());
        assertEquals(List.of("work_spec"), leafNode.sources());
        assertEquals(0, leafNode.children().size());
    }

    private static SysAttachmentType type(Long id, Long parentId, String code, int active) {
        var row = new SysAttachmentType();
        row.setTypeId(id);
        row.setParentId(parentId);
        row.setTypeCode(code);
        row.setTypeName(code);
        row.setIsActive(active);
        row.setHidden(0);
        row.setSortOrder(0);
        return row;
    }

    private static SysAttachmentTypeSource source(Long typeId, String code) {
        var row = new SysAttachmentTypeSource();
        row.setTypeId(typeId);
        row.setSourceCode(code);
        return row;
    }
}
