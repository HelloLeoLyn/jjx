package com.jjx.engineering.printing;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.Set;

/** 退役后的旧读写入口统一返回410；回退需恢复版本与数据库，配置不能重新开放旧表。 */
@Configuration
public class LegacyPrintingWriteGuard implements HandlerInterceptor, WebMvcConfigurer {
    private static final Set<String> CONTROLLERS=Set.of(
        "com.jjx.engineering.printing.artwork.ArtworkController",
        "com.jjx.engineering.printing.artwork.FilmLayoutController",
        "com.jjx.engineering.printing.artwork.FilmRequestController",
        "com.jjx.engineering.printing.screen.ScreenPlatePatternController");
    @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).addPathPatterns("/engineering/**"); }
    @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) {
        if(handler instanceof HandlerMethod method
            && CONTROLLERS.contains(method.getBeanType().getName()))LegacyPrintingRetirement.reject();
        return true;
    }
}
