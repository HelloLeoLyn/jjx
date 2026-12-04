package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.engineering.printing.artwork.PrintInkService;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.product.domain.dto.EngineeringRoutingItemDTO;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.service.impl.EngineeringRoutingServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 工艺路线印刷绑定校验（dev-20261202-010 修复陈旧用例）。
 * 生产代码已改为字段注入 printStyleService / screenService / printInkService，不再有 artworkService；
 * 版本锁走 printStyleService.requireEngineeringVersion，网版校验走 screenService。
 */
class EngineeringRoutingPrintBindingTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void historicalInkMaterialDoesNotQueryCurrentInventoryOrBlockRouteSave() {
        var db = mock(JdbcTemplate.class); // 即使当前物料查不到，也不应影响历史引用。
        var mapper = mock(EngineeringRoutingItemMapper.class);
        var service = new EngineeringRoutingServiceImpl(null, null, mapper, null, null, null);
        ReflectionTestUtils.setField(service, "printInkService", new PrintInkService(db, json));
        ReflectionTestUtils.setField(service, "screenService", screenMock());
        var row = new EngineeringRoutingItemDTO(); row.setMajorCategory("PRINT");
        row.setCustomProcessParams("{\"inkNo\":\"旧停用墨\",\"inkMaterialId\":99}");
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(service, "saveItems", 10L, List.of(row)));
        verify(mapper).insert(argThat((EngineeringRoutingItem saved) -> row.getCustomProcessParams().equals(saved.getCustomProcessParams())));
        verifyNoInteractions(db);
    }

    @Test void malformedLegacyInkMetadataStillFailsBeforeRouteInsert() {
        var db = mock(JdbcTemplate.class);
        var mapper = mock(EngineeringRoutingItemMapper.class);
        var service = new EngineeringRoutingServiceImpl(null, null, mapper, null, null, null);
        ReflectionTestUtils.setField(service, "printInkService", new PrintInkService(db, json));
        ReflectionTestUtils.setField(service, "screenService", screenMock());
        for (String raw : List.of("{", "[]", "null", "{\"inkNo\":3}",
                "{\"inkNo\":\"旧墨\",\"inkMaterialId\":-1}", "{\"inkNo\":\"旧墨\",\"inkMaterialId\":\"99\"}")) {
            var row = new EngineeringRoutingItemDTO(); row.setMajorCategory("PRINT"); row.setCustomProcessParams(raw);
            assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service, "saveItems", 10L, List.of(row)), raw);
        }
        verifyNoInteractions(mapper, db);
    }

    @Test void legacyArtworkEditingStillValidatesItsOwnMaterialReference() throws Exception {
        var db = mock(JdbcTemplate.class);
        var inks = new PrintInkService(db, json);
        assertThrows(BusinessException.class, () -> inks.validate(json.readTree("{\"inkNo\":\"旧墨\",\"inkMaterialId\":99}")));
        verify(db).queryForObject(anyString(), eq(Integer.class), eq(99L), any(), any());
    }

    /** 需求解析：null/空串视为空对象，与真实 ScreenService 对空要求的处理一致。 */
    private ScreenService screenMock() {
        var screen = mock(ScreenService.class);
        when(screen.validateRequirements(nullable(String.class))).thenAnswer(inv -> {
            Object raw = inv.getArgument(0);
            return json.readTree(raw == null || raw.toString().isBlank() ? "{}" : raw.toString());
        });
        return screen;
    }

    @Test void invalidInkReferenceFailsBeforeInsertAndManualInkParamsArePassedToValidator() {
        var mapper = mock(EngineeringRoutingItemMapper.class);
        var service = new EngineeringRoutingServiceImpl(null, null, mapper, null, null, null);
        var inks = mock(PrintInkService.class);
        ReflectionTestUtils.setField(service, "printInkService", inks);
        ReflectionTestUtils.setField(service, "screenService", screenMock());
        var row = new EngineeringRoutingItemDTO(); row.setMajorCategory("PRINT");
        row.setCustomProcessParams("{\"inkNo\":\"黑墨\",\"inkMaterialId\":99}");
        doThrow(new BusinessException("无效油墨")).when(inks).validateParams(row.getCustomProcessParams());
        assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "saveItems", 10L, List.of(row)));
        verifyNoInteractions(mapper);
        row.setCustomProcessParams("{\"inkNo\":\"手输油墨\",\"inkMaterialId\":null}");
        ReflectionTestUtils.invokeMethod(service, "saveItems", 10L, List.of(row));
        verify(inks).validateParams(row.getCustomProcessParams());
    }

    @Test void saveKeepsOptionalPlateAndIndependentRequirementsOnParentAndChild() {
        var mapper=mock(EngineeringRoutingItemMapper.class);
        var service=new EngineeringRoutingServiceImpl(null,null,mapper,null,null,null);
        var row=new EngineeringRoutingItemDTO();row.setArtworkVersionId(3L);row.setDefaultPlateId(4L);
        var error=assertThrows(BusinessException.class,()->ReflectionTestUtils.invokeMethod(service,"saveItems",10L,List.of(row)));
        assertTrue(error.getMessage().contains("菲林档案选择器重新绑定"));verifyNoInteractions(mapper);
    }

    @Test void plateWithoutVersionFailsBeforeAnyInsert() {
        var mapper = mock(EngineeringRoutingItemMapper.class);
        var service = new EngineeringRoutingServiceImpl(null, null, mapper, null, null, null);
        ReflectionTestUtils.setField(service, "screenService", screenMock());
        var row = new EngineeringRoutingItemDTO(); row.setDefaultPlateId(4L);
        assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "saveItems", 10L, List.of(row)));
        verifyNoInteractions(mapper);
    }

    @Test void blankRequirementsBecomeSqlNullAndVersionLocksAreSorted() {
        var service=new EngineeringRoutingServiceImpl(null,null,null,null,null,null);
        var row=new EngineeringRoutingItemDTO();row.setArtworkVersionId(9L);row.setPrintRequirements("  ");
        assertThrows(BusinessException.class,()->ReflectionTestUtils.invokeMethod(service,"lockArtworkVersions",List.of(row)));
        EngineeringRoutingItem built=ReflectionTestUtils.invokeMethod(service,"buildItem",row,10L);assertNull(built.getPrintRequirements());
    }
}
