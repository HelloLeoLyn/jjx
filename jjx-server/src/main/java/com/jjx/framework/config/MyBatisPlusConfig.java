package com.jjx.framework.config;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import com.jjx.system.utils.SecurityUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;

/**
 * MyBatis Plus 配置
 */
@Configuration
//@MapperScan({"com.jjx..*.mapper"})
public class MyBatisPlusConfig implements MetaObjectHandler {

    /**
     * 分页插件
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        // P2：version 乐观锁统一生效（ProductionTask 写路径 updateById 自动带 version 条件与自增）
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }

    /**
     * 自动填充创建时间、更新时间
     */
    @Override
    public void insertFill(MetaObject metaObject) {
        strictInsertFill(metaObject, "createTime", LocalDateTime.class, LocalDateTime.now());
        strictInsertFill(metaObject, "updateTime", LocalDateTime.class, LocalDateTime.now());
        strictInsertFill(metaObject, "createBy", String.class, getCurrentUsername());
        strictInsertFill(metaObject, "updateBy", String.class, getCurrentUsername());
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        // 实体从数据库读出旧时间后，strictUpdateFill 不会覆盖它，导致审计时间停滞。
        setFieldValByName("updateTime", LocalDateTime.now(), metaObject);
        setFieldValByName("updateBy", getCurrentUsername(), metaObject);
    }

    /**
     * 获取当前用户名
     */
    private static Long getCurrentUserid() {
        return StpUtil.getLoginIdAsLong();
    }

    /**
     * 获取当前用户名
     */
    private static String getCurrentUsername() {
        try {
            return StpUtil.getSession().getId();
        } catch (cn.dev33.satoken.exception.NotWebContextException | cn.dev33.satoken.exception.SaTokenContextException e) {
            // 异步/定时任务线程没有 Web 登录上下文：用事件触发人兜底，缺省 system
            String actor = SecurityUtils.getAsyncActor();
            return actor == null || actor.isBlank() ? "system" : actor;
        }
    }
}
