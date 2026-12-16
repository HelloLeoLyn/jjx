package com.jjx.inventory.scope;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记支持 scope=INK 的库存接口，由 {@link InventoryScopeInterceptor} 统一解析范围并做权限判定。
 *
 * <p>库存入口（scope 为空或 INVENTORY）继续按 inventory 权限判定；油墨入口（scope=INK）
 * 按 ink:view（读）/ ink:issue（写）判定。未标记的接口不改变原有权限与过滤行为。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface InventoryScopeAccess {

    /** 库存范围允许的权限（任一即可）。为空表示沿用该接口原先“登录即可”的兼容口径（任何非 ink 权限）。 */
    String[] inventory() default {};

    /** 油墨范围的动作类型：读用 ink:view，档案写用 ink:edit，出库/盘点写用 ink:issue。 */
    Action ink() default Action.READ;

    enum Action {
        READ, EDIT, ISSUE
    }
}
