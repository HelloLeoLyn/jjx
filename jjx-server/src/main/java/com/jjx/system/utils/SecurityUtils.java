package com.jjx.system.utils;

import cn.dev33.satoken.exception.NotWebContextException;
import cn.dev33.satoken.exception.SaTokenContextException;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.alibaba.fastjson2.JSON;
import com.jjx.system.domain.vo.LoginVO;

import java.util.List;
import java.util.Set;

public class SecurityUtils {
    private SecurityUtils() {
        /* This utility class should not be instantiated */
    }


    private static final ThreadLocal<LoginVO> USER_HOLDER = new ThreadLocal<>();
    /** 异步/定时任务线程的操作人：由事件载荷的触发人写入，供无 Web 上下文时审计字段兜底。 */
    private static final ThreadLocal<String> ASYNC_ACTOR = new ThreadLocal<>();

    public static void setLoginUser(LoginVO user) {
        USER_HOLDER.set(user);
    }

    public static LoginVO getLoginUser() {
        SaSession session;
        try {
            session = StpUtil.getSession();
        } catch (NotWebContextException | SaTokenContextException e) {
            return null;
        }
        Object loginVO = session.get("loginVO");
        if(loginVO==null){
            return null;
        }
        if(loginVO instanceof LoginVO){
            return (LoginVO) loginVO;
        }else{
            String jsonStr = JSON.toJSONString(loginVO);
            return JSON.parseObject(jsonStr, LoginVO.class);
        }
    }

    public static void clear() {
        USER_HOLDER.remove();
    }

    public static void setAsyncActor(String username) {
        if (username == null || username.isBlank()) {
            ASYNC_ACTOR.remove();
            return;
        }
        ASYNC_ACTOR.set(username);
    }

    public static void clearAsyncActor() {
        ASYNC_ACTOR.remove();
    }

    public static String getAsyncActor() {
        return ASYNC_ACTOR.get();
    }

    public static Long getUserId() {
        try {
            return StpUtil.getLoginIdAsLong();
        } catch (NotWebContextException | SaTokenContextException e) {
            return null;
        }
    }

    public static String getUsername() {
        LoginVO user = getLoginUser();
        if (user != null && user.getUserInfo() != null) {
            return user.getUserInfo().getUserName();
        }
        return ASYNC_ACTOR.get();
    }

    public static String getRealName() {
        LoginVO user = getLoginUser();
        return user != null && user.getUserInfo() != null ? user.getUserInfo().getRealName() : null;
    }

    /**
     * 人员「显示名」：写进 *Name 展示字段的字符串。
     * 2026-09-21（dev-20260921-007）：显示类字段一律用昵称/姓名，账号名只进 create_by/username 列，
     * 否则同一个人会在列表、打印件里出现「账号名 / 姓名」两种写法（报价单列表销售员不一致实例）。
     */
    public static String getDisplayName() {
        String realName = getRealName();
        if (realName != null && !realName.isBlank()) {
            return realName;
        }
        return getUsername();
    }

    public static Long getTenantId() {
        return 1L;
    }

    public static Boolean hasPermission(String permission){
        LoginVO user = getLoginUser();
        if (user == null || user.getPermissions() == null) return false;
        Set<String> permissions = user.getPermissions();
        if(permissions.contains("*:*:*")){
            return true;
        }
        return permissions.contains(permission);
    }

    /**
     * 当前用户是否持有指定 role_key（来自 SaToken StpInterface，实时查询 sys_role_role_key）
     */
    public static boolean hasRole(String roleKey) {
        try {
            List<String> roles = StpUtil.getRoleList();
            return roles != null && roles.contains(roleKey);
        } catch (Exception e) {
            return false;
        }
    }

}
