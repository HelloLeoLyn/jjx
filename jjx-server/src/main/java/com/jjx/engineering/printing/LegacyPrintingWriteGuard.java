package com.jjx.engineering.printing;

import com.jjx.common.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import java.util.Set;

/** 阶段二封闭旧维护入口，保留GET历史读取。显式配置 false 可在受控回退时恢复旧入口。 */
@Configuration
public class LegacyPrintingWriteGuard implements HandlerInterceptor, WebMvcConfigurer {
    @Value("${jjx.printing.legacy-read-only:true}") private boolean readOnly=true;
    private static final Set<String> CONTROLLERS=Set.of(
        "com.jjx.engineering.printing.artwork.ArtworkController",
        "com.jjx.engineering.printing.artwork.FilmLayoutController",
        "com.jjx.engineering.printing.artwork.FilmRequestController",
        "com.jjx.engineering.printing.screen.ScreenPlatePatternController");
    @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).addPathPatterns("/engineering/**"); }
    @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) {
        if(readOnly && !Set.of("GET","HEAD","OPTIONS").contains(request.getMethod()) && handler instanceof HandlerMethod method
            && CONTROLLERS.contains(method.getBeanType().getName()))throw new BusinessException(409,"旧印刷模型已只读，请使用菲林档案、样式与实体底片入口");
        return true;
    }
}
