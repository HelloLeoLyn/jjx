package com.jjx.system;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.jjx.system.controller.SysAttachmentTypeController;
import com.jjx.system.domain.vo.AttachmentTypeNodeVO;
import com.jjx.system.service.AttachmentDocumentTypeService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 附件类型维护接口：路由、视图与编辑权限分离（dev-20261204-014）。 */
class SysAttachmentTypeControllerTest {

    private final AttachmentDocumentTypeService types = mock(AttachmentDocumentTypeService.class);
    private final SysAttachmentTypeController controller = new SysAttachmentTypeController(types);

    private static StpLogic loggedInWith(List<String> permissions) {
        StpLogic logic = spy(new StpLogic("login"));
        doReturn(42L).when(logic).getLoginId();
        doReturn(permissions).when(logic).getPermissionList(any());
        return logic;
    }

    @Test
    void viewPermissionCanReadTreeAndSourceWhitelist() throws Exception {
        StpLogic original = StpUtil.getStpLogic();
        try {
            StpUtil.setStpLogic(loggedInWith(List.of("system:attachment-type:view")));
            when(types.tree()).thenReturn(List.of(new AttachmentTypeNodeVO(1L, "CUSTOMER_DOC", "客户资料", null,
                    false, 1, 0, null, null, List.of(), List.of())));
            when(types.sourceOptions()).thenReturn(List.of("product", "work_spec"));
            var mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(new SaInterceptor()).build();
            mvc.perform(get("/system/attachment-type/tree")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].code").value("CUSTOMER_DOC"));
            mvc.perform(get("/system/attachment-type/sources")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[1]").value("work_spec"));
            verify(types, never()).create(any());
        } finally {
            StpUtil.setStpLogic(original);
        }
    }

    @Test
    void viewWithoutEditCannotWrite() throws Exception {
        StpLogic original = StpUtil.getStpLogic();
        try {
            StpUtil.setStpLogic(loggedInWith(List.of("system:attachment-type:view")));
            var mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(new SaInterceptor()).build();
            var denied = assertThrows(ServletException.class, () -> mvc.perform(post("/system/attachment-type")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"parentCode\":null,\"code\":\"X\",\"name\":\"X\"}")));
            assertEquals("system:attachment-type:edit",
                    assertInstanceOf(NotPermissionException.class, denied.getCause()).getPermission());
            verifyNoInteractions(types);
        } finally {
            StpUtil.setStpLogic(original);
        }
    }

    @Test
    void noPermissionCannotReadTree() {
        StpLogic original = StpUtil.getStpLogic();
        try {
            StpUtil.setStpLogic(loggedInWith(List.of("system:dict:view")));
            var mvc = MockMvcBuilders.standaloneSetup(controller).addInterceptors(new SaInterceptor()).build();
            var denied = assertThrows(ServletException.class, () -> mvc.perform(get("/system/attachment-type/tree")));
            assertEquals("system:attachment-type:view",
                    assertInstanceOf(NotPermissionException.class, denied.getCause()).getPermission());
            verifyNoInteractions(types);
        } finally {
            StpUtil.setStpLogic(original);
        }
    }
}
