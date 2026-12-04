package com.jjx.system;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.jjx.system.controller.SysDictController;
import com.jjx.system.domain.vo.SysDictItemVO;
import com.jjx.system.service.SysDictService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 字典项管理列表接口：维护列表必须包含停用项（否则停用后无法重新启用），且必须走 system:dict:query 权限。
 */
class SysDictItemManageQueryTest {

    private static final String BASE = "/system/dict/items/";

    private final SysDictService dictService = mock(SysDictService.class);
    private final SysDictController controller = new SysDictController(dictService);

    @Test
    void manageListReturnsDisabledItemsAndDoesNotUseDropdownCache() throws Exception {
        StpLogic original = StpUtil.getStpLogic();
        try {
            StpLogic logic = spy(new StpLogic("login"));
            doReturn(42L).when(logic).getLoginId();
            doReturn(List.of("system:dict:query")).when(logic).getPermissionList(any());
            StpUtil.setStpLogic(logic);

            when(dictService.selectAllItemsByDictCode("brand")).thenReturn(List.of(item("CHL", 0)));
            var mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(new SaInterceptor()).build();

            mvc.perform(get(BASE + "brand"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].itemKey").value("CHL"))
                    .andExpect(jsonPath("$.data[0].isActive").value(0));
            verify(dictService).selectAllItemsByDictCode("brand");
            verify(dictService, never()).selectActiveItemsByDictCode(any());
        } finally {
            StpUtil.setStpLogic(original);
        }
    }

    @Test
    void manageListRequiresSystemDictQueryPermission() {
        StpLogic original = StpUtil.getStpLogic();
        try {
            StpLogic logic = spy(new StpLogic("login"));
            doReturn(42L).when(logic).getLoginId();
            doReturn(List.of("system:dict:list")).when(logic).getPermissionList(any());
            StpUtil.setStpLogic(logic);
            var mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(new SaInterceptor()).build();

            var denied = assertThrows(ServletException.class, () -> mvc.perform(get(BASE + "brand")));
            assertEquals("system:dict:query",
                    assertInstanceOf(NotPermissionException.class, denied.getCause()).getPermission());
            verifyNoInteractions(dictService);
        } finally {
            StpUtil.setStpLogic(original);
        }
    }

    private static SysDictItemVO item(String key, int isActive) {
        var vo = new SysDictItemVO();
        vo.setItemId(7L);
        vo.setDictCode("brand");
        vo.setItemKey(key);
        vo.setItemValue(key);
        vo.setIsActive(isActive);
        return vo;
    }
}
