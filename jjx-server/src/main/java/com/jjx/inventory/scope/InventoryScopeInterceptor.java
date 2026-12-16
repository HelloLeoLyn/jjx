package com.jjx.inventory.scope;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 统一库存范围拦截器：解析 scope、判定权限、把结果写入 {@link InventoryScopeContext}。
 * 仅对标注了 {@link InventoryScopeAccess} 的接口生效；其它接口行为不变。
 */
@Component
@RequiredArgsConstructor
public class InventoryScopeInterceptor implements HandlerInterceptor {

    private final InventoryScopeService scopeService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        InventoryScopeContext.clear();
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        InventoryScopeAccess access = handlerMethod.getMethodAnnotation(InventoryScopeAccess.class);
        if (access == null) {
            return true;
        }
        InventoryScope scope = scopeService.resolveRequestScope(
                request.getParameter("scope"), access.inventory(), access.ink());
        InventoryScopeContext.set(scope);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        InventoryScopeContext.clear();
    }
}
