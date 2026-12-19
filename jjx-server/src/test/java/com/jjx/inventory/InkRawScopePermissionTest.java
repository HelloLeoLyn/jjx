package com.jjx.inventory;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.inventory.controller.InventoryMaterialController;
import com.jjx.inventory.controller.InventoryOutboundController;
import com.jjx.inventory.controller.InventoryStockController;
import com.jjx.inventory.controller.InventoryStocktakeController;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.dto.query.OutboundQueryDTO;
import com.jjx.inventory.dto.query.StockQueryDTO;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.scope.InventoryScopeInterceptor;
import com.jjx.inventory.scope.InventoryScopeService;
import com.jjx.inventory.service.InventoryMaterialService;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.inventory.service.InventoryStockService;
import com.jjx.inventory.service.InventoryStocktakeService;
import com.jjx.system.config.GlobalExceptionHandler;
import com.jjx.system.service.LogSaveService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 油墨原料范围（dev-20261216-007）权限与过滤反例：
 * 1) 仅持 ink:view 的油墨管理员请求 scope=INK 时，服务端强制 materialMeta=INK/warehouse=WH-INK；
 * 2) 去掉/篡改 scope 或业务过滤参数不能绕过过滤；
 * 3) 显式 scope=INVENTORY 但无库存权限时拒绝；
 * 4) 出库写操作需要 ink:issue，仅 ink:view 不能写；
 * 5) 库存入口（无 scope + inventory 权限）保持不加过滤的默认行为。
 */
class InkRawScopePermissionTest {
    static {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "test"),
                InventoryMaterial.class);
    }

    private InventoryScopeService scopeService() {
        InventoryWarehouseMapper warehouses = mock(InventoryWarehouseMapper.class);
        when(warehouses.selectWarehouseIdByCode("WH-INK")).thenReturn(3L);
        InventoryMaterialMapper materials = mock(InventoryMaterialMapper.class);
        InventoryMaterial ink = new InventoryMaterial();
        ink.setMaterialId(9001L);
        ink.setMaterialCode("INK001");
        ink.setMaterialName("油墨原料");
        ink.setMaterialMeta("INK");
        ink.setStatus(1);
        when(materials.selectById(9001L)).thenReturn(ink);
        when(materials.selectList(any())).thenReturn(List.of(ink));
        return new InventoryScopeService(warehouses, materials, mock(InventoryItemMapper.class));
    }

    private StpLogic loginWith(String... perms) {
        StpLogic logic = spy(new StpLogic("login"));
        doReturn(42L).when(logic).getLoginId();
        doReturn(List.of(perms)).when(logic).getPermissionList(any());
        return logic;
    }

    private MockMvc mvc(Object controller, InventoryScopeService scopeService) {
        return MockMvcBuilders.standaloneSetup(controller)
                .addInterceptors(new SaInterceptor(), new InventoryScopeInterceptor(scopeService))
                .setControllerAdvice(new GlobalExceptionHandler(mock(LogSaveService.class)))
                .build();
    }

    private void withPermissions(StpLogic logic, ThrowingRunnable action) throws Exception {
        StpLogic original = StpUtil.getStpLogic();
        StpUtil.setStpLogic(logic);
        try {
            action.run();
        } finally {
            StpUtil.setStpLogic(original);
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @Test
    void inkReadForcesInkMaterialAndIgnoresClientMaterialMeta() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryMaterialService materialService = mock(InventoryMaterialService.class);
        InventoryMaterialController controller = new InventoryMaterialController(
                materialService, null, null, null, null, null);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(get("/inventory/material/page")
                                .param("scope", "INK")
                                .param("materialMeta", "PET"))
                        .andExpect(status().isOk()));

        ArgumentCaptor<MaterialQueryDTO> captor = ArgumentCaptor.forClass(MaterialQueryDTO.class);
        verify(materialService).pageQuery(captor.capture());
        assertEquals("INK", captor.getValue().getMaterialMeta(),
                "scope=INK 时服务端必须覆盖前端传入的 materialMeta");
    }

    @Test
    void inkReadWithoutScopeParamStillAutoScopesToInkInsteadOfReturningAll() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryMaterialService materialService = mock(InventoryMaterialService.class);
        InventoryMaterialController controller = new InventoryMaterialController(
                materialService, null, null, null, null, null);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(get("/inventory/material/page")
                                .param("materialMeta", "PET"))
                        .andExpect(status().isOk()));

        ArgumentCaptor<MaterialQueryDTO> captor = ArgumentCaptor.forClass(MaterialQueryDTO.class);
        verify(materialService).pageQuery(captor.capture());
        assertEquals("INK", captor.getValue().getMaterialMeta(),
                "仅持 ink 权限且未传 scope 时也必须落到油墨范围，不能读全量");
    }

    @Test
    void inkUserCannotForceInventoryScopeWithoutInventoryPermission() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryMaterialService materialService = mock(InventoryMaterialService.class);
        InventoryMaterialController controller = new InventoryMaterialController(
                materialService, null, null, null, null, null);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(get("/inventory/material/page")
                                .param("scope", "INVENTORY"))
                        .andExpect(jsonPath("$.code").value(403)));

        verify(materialService, never()).pageQuery(any());
    }

    @Test
    void inventoryScopeKeepsOriginalUnfilteredBehavior() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryStockService stockService = mock(InventoryStockService.class);
        InventoryStockController controller = new InventoryStockController(stockService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("inventory:stock:view"), () ->
                mvc.perform(get("/inventory/stock/list")
                                .param("materialMeta", "PET")
                                .param("warehouseId", "3"))
                        .andExpect(status().isOk()));

        ArgumentCaptor<StockQueryDTO> captor = ArgumentCaptor.forClass(StockQueryDTO.class);
        verify(stockService).page(captor.capture());
        assertEquals("PET", captor.getValue().getMaterialMeta(), "库存入口不得改变原查询条件");
        assertEquals(3L, captor.getValue().getWarehouseId(), "库存入口不得改变原仓库条件");
    }

    @Test
    void inkStockListForcesInkMaterialAndRawWarehouse() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryStockService stockService = mock(InventoryStockService.class);
        InventoryStockController controller = new InventoryStockController(stockService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(get("/inventory/stock/list")
                                .param("scope", "INK")
                                .param("materialMeta", "PET")
                                .param("warehouseId", "3")
                                .param("itemType", "PRODUCT"))
                        .andExpect(status().isOk()));

        ArgumentCaptor<StockQueryDTO> captor = ArgumentCaptor.forClass(StockQueryDTO.class);
        verify(stockService).page(captor.capture());
        assertEquals("INK", captor.getValue().getMaterialMeta());
        assertEquals(3L, captor.getValue().getWarehouseId());
        assertEquals("MATERIAL", captor.getValue().getItemType());
    }

    @Test
    void inkOutboundListForcesRawWarehouseAndInkScope() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryOutboundService outboundService = mock(InventoryOutboundService.class);
        InventoryOutboundController controller = new InventoryOutboundController(outboundService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(get("/inventory/outbound/list")
                                .param("scope", "INK")
                                .param("warehouseId", "3"))
                        .andExpect(status().isOk()));

        ArgumentCaptor<OutboundQueryDTO> captor = ArgumentCaptor.forClass(OutboundQueryDTO.class);
        verify(outboundService).page(captor.capture());
        assertEquals(3L, captor.getValue().getWarehouseId());
        assertEquals("INK", captor.getValue().getScopeMaterialMeta());
    }

    @Test
    void inkIssueIsRequiredForInkOutboundWriteAndInkViewAloneIsRejected() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryOutboundService outboundService = mock(InventoryOutboundService.class);
        when(outboundService.create(any())).thenReturn(1L);
        InventoryOutboundController controller = new InventoryOutboundController(outboundService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);
        String body = new ObjectMapper().writeValueAsString(java.util.Map.of(
                "warehouseId", 3,
                "items", List.of(java.util.Map.of("materialId", 9001))));

        withPermissions(loginWith("ink:view"), () ->
                mvc.perform(post("/inventory/outbound/create")
                                .param("scope", "INK")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200))));
        verify(outboundService, never()).create(any());

        withPermissions(loginWith("ink:issue"), () ->
                mvc.perform(post("/inventory/outbound/create")
                                .param("scope", "INK")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isOk()));
        verify(outboundService).create(any());
    }

    @Test
    void inventoryScopeOnOutboundStillUsesInventoryPermission() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryOutboundService outboundService = mock(InventoryOutboundService.class);
        when(outboundService.create(any())).thenReturn(1L);
        InventoryOutboundController controller = new InventoryOutboundController(outboundService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);
        String body = new ObjectMapper().writeValueAsString(java.util.Map.of(
                "warehouseId", 2,
                "items", List.of(java.util.Map.of("materialId", 9001))));

        withPermissions(loginWith("ink:issue"), () ->
                mvc.perform(post("/inventory/outbound/create")
                                .param("scope", "INVENTORY")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200))));
        verify(outboundService, never()).create(any());

        withPermissions(loginWith("inventory:outbound:add"), () ->
                mvc.perform(post("/inventory/outbound/create")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andExpect(status().isOk()));
        verify(outboundService).create(any());
    }

    @Test
    void inkStocktakeCreateForcesRawWarehouseAndInkMaterials() throws Exception {
        InventoryScopeService scopeService = scopeService();
        InventoryStocktakeService stocktakeService = mock(InventoryStocktakeService.class);
        when(stocktakeService.create(any())).thenReturn(1L);
        InventoryStocktakeController controller = new InventoryStocktakeController(stocktakeService);
        controller.setScopeService(scopeService);
        MockMvc mvc = mvc(controller, scopeService);

        String wrongWarehouse = new ObjectMapper().writeValueAsString(java.util.Map.of(
                "warehouseId", 2, "materialIds", "all"));
        withPermissions(loginWith("ink:issue"), () ->
                mvc.perform(post("/inventory/stocktake/create")
                                .param("scope", "INK")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(wrongWarehouse))
                        .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200))));
        verify(stocktakeService, never()).create(any());

        String inkWarehouse = new ObjectMapper().writeValueAsString(java.util.Map.of(
                "warehouseId", 3, "materialIds", "all"));
        withPermissions(loginWith("ink:issue"), () ->
                mvc.perform(post("/inventory/stocktake/create")
                                .param("scope", "INK")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(inkWarehouse))
                        .andExpect(status().isOk()));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(stocktakeService).create(captor.capture());
        assertEquals(3, captor.getValue().get("warehouseId"));
        assertEquals("9001", captor.getValue().get("materialIds"));
    }

    @Test
    void scopeParserRejectsUnknownValue() {
        InventoryScopeService scopeService = scopeService();
        assertNotEquals(null, scopeService.parse("INK"));
        assertEquals("INK", scopeService.parse("ink").materialMeta());
        org.junit.jupiter.api.Assertions.assertThrows(
                com.jjx.common.exception.BusinessException.class,
                () -> scopeService.parse("PET"));
    }
}
