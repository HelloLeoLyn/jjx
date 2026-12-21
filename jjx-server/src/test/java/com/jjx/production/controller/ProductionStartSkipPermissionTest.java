package com.jjx.production.controller;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import com.jjx.production.domain.dto.ProductionStartSkipDTO;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.production.service.ProductionStartSkipService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.web.method.HandlerMethod;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionStartSkipPermissionTest {
    @Test void interceptorRejectsApplyAndReviewWithoutTheirSeparatePermissions() throws Exception {
        var granted=new HashSet<String>();
        var previous=StpUtil.getStpLogic();
        var logic=new StpLogic(previous.getLoginType()){
            @Override public void checkPermissionAnd(String... permissions){
                for(String permission:permissions)if(!granted.contains(permission))throw new NotPermissionException(permission);
            }
        };
        var skips=mock(ProductionStartSkipService.class);
        var controller=new ProductionOrderController(mock(ProductionOrderService.class),skips);
        var interceptor=new SaInterceptor();
        try {
            StpUtil.setStpLogic(logic);
            var request=new MockHttpServletRequest();var response=new MockHttpServletResponse();
            var apply=new HandlerMethod(controller,ProductionOrderController.class.getMethod("applyStartSkip",Long.class,ProductionStartSkipDTO.Apply.class));
            var approve=new HandlerMethod(controller,ProductionOrderController.class.getMethod("approveStartSkip",Long.class,ProductionStartSkipDTO.Review.class));
            var reject=new HandlerMethod(controller,ProductionOrderController.class.getMethod("rejectStartSkip",Long.class,ProductionStartSkipDTO.Review.class));
            assertThrows(NotPermissionException.class,()->interceptor.preHandle(request,response,apply));
            granted.add("production:order:start:skip:apply");assertTrue(interceptor.preHandle(request,response,apply));
            assertThrows(NotPermissionException.class,()->interceptor.preHandle(request,response,approve));
            assertThrows(NotPermissionException.class,()->interceptor.preHandle(request,response,reject));
            verifyNoInteractions(skips);
            granted.add("production:order:start:skip:approve");
            assertTrue(interceptor.preHandle(request,response,approve));assertTrue(interceptor.preHandle(request,response,reject));
        } finally {StpUtil.setStpLogic(previous);}
    }
}
