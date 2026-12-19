package com.jjx.inventory;

import com.jjx.inventory.controller.InventoryMaterialController;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.service.InventoryMaterialService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 物料管理列表参数绑定（dev-20261219-017）：excludeInk 由请求参数原样绑定，公共 search 不传时保持默认。
 * 这里不走权限拦截器，只验证 Spring 参数绑定与 Controller 透传。
 */
class MaterialExcludeInkControllerTest {

    private MockMvc mvc(InventoryMaterialService materialService) {
        InventoryMaterialController controller = new InventoryMaterialController(
                materialService, null, null, null, null, null);
        return MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void materialPageBindsExcludeInkParam() throws Exception {
        InventoryMaterialService materialService = mock(InventoryMaterialService.class);
        mvc(materialService).perform(get("/inventory/material/page").param("excludeInk", "true"))
                .andExpect(status().isOk());

        ArgumentCaptor<MaterialQueryDTO> captor = ArgumentCaptor.forClass(MaterialQueryDTO.class);
        verify(materialService).pageQuery(captor.capture());
        assertEquals(Boolean.TRUE, captor.getValue().getExcludeInk());
    }

    @Test
    void publicSearchWithoutExcludeInkParamKeepsDefault() throws Exception {
        InventoryMaterialService materialService = mock(InventoryMaterialService.class);
        mvc(materialService).perform(get("/inventory/material/search").param("keyword", "油墨"))
                .andExpect(status().isOk());

        ArgumentCaptor<MaterialQueryDTO> captor = ArgumentCaptor.forClass(MaterialQueryDTO.class);
        verify(materialService).search(captor.capture());
        assertNull(captor.getValue().getExcludeInk(), "公共 search 不传 excludeInk 时保持默认行为");
    }
}
