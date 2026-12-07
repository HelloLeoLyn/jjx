package com.jjx.product.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.engineering.printing.film.FilmEngineeringQuery;
import com.jjx.engineering.printing.film.FilmEngineeringService;
import com.jjx.product.domain.dto.EngineeringRoutingItemDTO;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.product.service.RoutingFilmFreezeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 提交/审批的版本冻结编排（任务码 dev-20261207-004）。 */
class EngineeringRoutingPrintFreezeTest {
    final ObjectMapper json = new ObjectMapper();
    EngineeringRoutingMapper routingMapper;
    EngineeringRoutingItemMapper itemMapper;
    EngineeringRoutingServiceImpl service;
    FakeFreeze freeze;
    FilmEngineeringService bindings;
    FilmEngineeringQuery filmQuery;

    /** Java 25 下 ByteBuddy 不能内联 mock 本工程新编译的具体类，用手写子类代替。 */
    static class FakeFreeze extends RoutingFilmFreezeService {
        Frozen result;
        Choice choice = new Choice(5L, 2);
        RuntimeException error;
        boolean freezeCalled;
        boolean verifyCalled;
        long verifyVersionId;

        FakeFreeze() {
            super(null, null, null, null, null, null, new ObjectMapper());
        }

        @Override
        public Frozen freeze(long productId, long styleId, Long currentFilmId) {
            freezeCalled = true;
            if (error != null) throw error;
            return result;
        }

        @Override
        public Frozen verify(long productId, long versionId, long styleId, String storedJson, Long currentFilmId) {
            verifyCalled = true;
            verifyVersionId = versionId;
            if (error != null) throw error;
            return result;
        }

        @Override
        public Choice choose(long productId, long styleId) {
            if (error != null) throw error;
            return choice;
        }
    }

    @BeforeEach
    void setUp() {
        routingMapper = mock(EngineeringRoutingMapper.class);
        itemMapper = mock(EngineeringRoutingItemMapper.class);
        service = new EngineeringRoutingServiceImpl(routingMapper, null, itemMapper, null, null, null);
        // ServiceImpl.getById 走 protected baseMapper 字段，构造器不会回填。
        ReflectionTestUtils.setField(service, "baseMapper", routingMapper);
        freeze = new FakeFreeze();
        bindings = mock(FilmEngineeringService.class);
        filmQuery = mock(FilmEngineeringQuery.class);
        ReflectionTestUtils.setField(service, "routingFilmFreeze", freeze);
        ReflectionTestUtils.setField(service, "filmBindings", bindings);
        ReflectionTestUtils.setField(service, "filmQuery", filmQuery);
        when(itemMapper.updateById(any(EngineeringRoutingItem.class))).thenReturn(1);
        when(bindings.requirements(any(), any())).thenReturn("{}");
        when(filmQuery.stylesByIds(any())).thenReturn(List.of(
            Map.of("styleId", 1L, "styleNo", "ST1", "productId", 1L, "status", FilmEngineeringQuery.STYLE_ACTIVE)));
    }

    private EngineeringRouting routing(int status) {
        EngineeringRouting routing = new EngineeringRouting();
        routing.setRoutingId(1L);
        routing.setRoutingCode("R1");
        routing.setRoutingVersion("V1");
        routing.setApproveStatus(status);
        routing.setOutputType("PRODUCT");
        routing.setOutputId(1L);
        routing.setProductId(1L);
        return routing;
    }

    private EngineeringRoutingItem printRow(long styleId) {
        EngineeringRoutingItem row = new EngineeringRoutingItem();
        row.setItemId(11L);
        row.setRoutingId(1L);
        row.setMajorCategory("PRINT");
        row.setProcessName("面板印刷");
        row.setFilmId(10L);
        row.setFilmStyleJson("{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":" + styleId
            + ",\"styleNo\":\"ST" + styleId + "\",\"inkColor\":\"RED\"}]}");
        return row;
    }

    private RoutingFilmFreezeService.Frozen frozen(long versionId, int versionNo, long styleId) {
        ObjectNode version = json.createObjectNode().put("model", "FILM_VERSION").put("schemaVersion", 1)
            .put("productId", 1).put("masterId", 1).put("versionId", versionId).put("versionNo", versionNo);
        version.putArray("styles").addObject().put("styleId", styleId).put("styleNo", "ST" + styleId)
            .put("inkColor", "RED");
        ObjectNode styles = json.createObjectNode().put("model", "FILM").put("filmId", 10)
            .put("versionId", versionId).put("versionNo", versionNo);
        styles.putArray("styles").addObject().put("styleId", styleId).put("styleNo", "ST" + styleId)
            .put("inkColor", "RED");
        return new RoutingFilmFreezeService.Frozen(versionId, versionNo, version, styles, 10L);
    }

    @Test
    void submitFreezesCurrentVersionAndWritesRowIdentity() {
        var routing = routing(1);
        var row = printRow(1L);
        when(routingMapper.selectForUpdate(1L)).thenReturn(routing);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));
        freeze.result = frozen(5L, 2, 1L);

        service.submitApprove(1L);

        assertTrue(freeze.freezeCalled);
        assertEquals(5L, row.getFilmVersionId());
        assertEquals(2, row.getFilmVersionNo());
        assertTrue(row.getFilmVersionJson().contains("FILM_VERSION"));
        assertTrue(row.getFilmStyleJson().contains("\"versionNo\":2"));
        assertEquals("{}", row.getPrintRequirements());
        verify(itemMapper).updateById(row);
        assertEquals(2, routing.getApproveStatus());
        verify(routingMapper).updateById(routing);
    }

    @Test
    void approveVerifiesTheAlreadyFrozenVersionInsteadOfFollowingLatest() {
        var routing = routing(2);
        var row = printRow(1L);
        row.setFilmVersionId(5L);
        row.setFilmVersionNo(2);
        row.setFilmVersionJson("{\"model\":\"FILM_VERSION\",\"versionId\":5}");
        when(routingMapper.selectForUpdate(1L)).thenReturn(routing);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));
        freeze.result = frozen(5L, 2, 1L);

        service.approve(1L, null);

        assertFalse(freeze.freezeCalled);
        assertTrue(freeze.verifyCalled);
        assertEquals(5L, freeze.verifyVersionId);
        assertEquals(3, routing.getApproveStatus());
    }

    @Test
    void legacyPendingRouteIsFrozenAtApprove() {
        var routing = routing(2);
        var row = printRow(1L);
        when(routingMapper.selectForUpdate(1L)).thenReturn(routing);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));
        freeze.result = frozen(5L, 2, 1L);

        service.approve(1L, null);

        assertTrue(freeze.freezeCalled);
        assertEquals(5L, row.getFilmVersionId());
        assertEquals(3, routing.getApproveStatus());
    }

    @Test
    void submitBlocksWhenPrintRowHasNoStyle() {
        var routing = routing(1);
        var row = printRow(1L);
        row.setFilmStyleJson("{\"model\":\"FILM\",\"filmId\":10,\"styles\":[]}");
        when(routingMapper.selectForUpdate(1L)).thenReturn(routing);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));

        var error = assertThrows(BusinessException.class, () -> service.submitApprove(1L));
        assertTrue(error.getMessage().contains("必须选择一个菲林样式"), error.getMessage());
        assertFalse(freeze.freezeCalled);
        assertEquals(1, routing.getApproveStatus());
    }

    @Test
    void submitBlocksWhenVersionCannotBeDerived() {
        var routing = routing(1);
        var row = printRow(1L);
        when(routingMapper.selectForUpdate(1L)).thenReturn(routing);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));
        freeze.error = new BusinessException(422, "没有已发布菲林版本");

        var error = assertThrows(BusinessException.class, () -> service.submitApprove(1L));
        assertTrue(error.getMessage().contains("没有已发布菲林版本"));
        verify(itemMapper, never()).updateById(any(EngineeringRoutingItem.class));
        assertEquals(1, routing.getApproveStatus());
    }

    @Test
    void previewReportsVersionNumbersWithTheSameResolution() {
        var routing = routing(1);
        var row = printRow(1L);
        when(routingMapper.selectById(1L)).thenReturn(routing);
        when(itemMapper.selectList(any())).thenReturn(List.of(row));

        var preview = service.previewPrintFreeze(1L);

        assertEquals(1, preview.size());
        assertEquals(11L, preview.getFirst().get("itemId"));
        assertEquals("ST1", preview.getFirst().get("styleNo"));
        assertEquals(5L, preview.getFirst().get("versionId"));
        assertEquals(2, preview.getFirst().get("versionNo"));
    }

    @Test
    void draftSaveCannotForgeClientVersionIdentity() {
        var dto = new EngineeringRoutingItemDTO();
        dto.setItemId(99L);
        dto.setMajorCategory("PRINT");
        dto.setProcessName("面板印刷");
        dto.setFilmVersionId(5L);
        dto.setFilmVersionNo(2);
        dto.setFilmVersionJson("{\"model\":\"FILM_VERSION\"}");

        var item = (EngineeringRoutingItem) ReflectionTestUtils.invokeMethod(service, "buildItem", dto, 1L);

        assertNull(item.getFilmVersionId());
        assertNull(item.getFilmVersionNo());
        assertNull(item.getFilmVersionJson());
    }
}
