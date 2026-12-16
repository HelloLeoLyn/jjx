package com.jjx.inventory.scope;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 注册库存范围拦截器（只覆盖 /inventory/**，其它模块不受影响）。
 */
@Configuration
@RequiredArgsConstructor
public class InventoryScopeWebConfig implements WebMvcConfigurer {

    private final InventoryScopeInterceptor inventoryScopeInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(inventoryScopeInterceptor).addPathPatterns("/inventory/**");
    }
}
