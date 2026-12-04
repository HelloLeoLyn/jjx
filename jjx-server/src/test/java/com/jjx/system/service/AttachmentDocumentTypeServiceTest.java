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
    void createRejectsTypeWithoutSources() {
        when(typeMapper.selectOne(any())).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("CUSTOMER_DOC");
        dto.setCode("CUSTOMER_DRAWING");
        dto.setName("客户图纸");
        dto.setSources(List.of());
        var error = assertThrows(BusinessException.class, () -> service.create(dto));
        assertEquals("二级类型至少选择一个可用来源", error.getMessage());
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
    void createRejectsSecondLevelParent() {
        when(typeMapper.selectOne(any())).thenReturn(type(2L, 1L, "CUSTOMER_DRAWING", 1));
        var dto = new AttachmentTypeDTO();
        dto.setParentCode("CUSTOMER_DRAWING");
        dto.setCode("SUB_TYPE");
        dto.setName("三级");
        dto.setSources(List.of("product"));
        var error = assertThrows(BusinessException.class, () -> service.create(dto));
        assertTrue(error.getMessage().contains("只能挂到一级分类下"));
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
        assertTrue(error.getMessage().contains("还有二级类型"));
    }

    @Test
    void disablingCategoryWithActiveChildrenIsRejected() {
        when(typeMapper.selectById(1L)).thenReturn(type(1L, null, "CUSTOMER_DOC", 1));
        when(typeMapper.selectCount(any())).thenReturn(2L);
        var error = assertThrows(BusinessException.class, () -> service.changeStatus(1L, 0));
        assertTrue(error.getMessage().contains("启用的二级类型"));
    }

    @Test
    void treeGroupsTypesUnderCategories() {
        var category = type(1L, null, "CUSTOMER_DOC", 1);
        category.setTypeName("客户资料");
        var item = type(2L, 1L, "CUSTOMER_DRAWING", 1);
        item.setTypeName("客户图纸");
        when(typeMapper.selectList(any())).thenReturn(List.of(category, item));
        when(sourceMapper.selectList(any())).thenReturn(List.of(source(2L, "product")));
        List<AttachmentTypeNodeVO> tree = service.tree();
        assertEquals(1, tree.size());
        assertEquals("CUSTOMER_DOC", tree.get(0).code());
        assertEquals(1, tree.get(0).children().size());
        assertEquals(List.of("product"), tree.get(0).children().get(0).sources());
        assertEquals("CUSTOMER_DOC", tree.get(0).children().get(0).parentCode());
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
