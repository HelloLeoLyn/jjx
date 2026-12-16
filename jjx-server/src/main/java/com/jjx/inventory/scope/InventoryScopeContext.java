package com.jjx.inventory.scope;

/**
 * 当前 HTTP 请求解析出的库存范围。
 *
 * <p>由 {@link InventoryScopeInterceptor} 在进入 Controller 前写入、请求结束后清理；
 * 非 HTTP 调用或未命中范围拦截器的旧链路默认仍是库存范围，保持原行为不变。
 */
public final class InventoryScopeContext {

    private static final ThreadLocal<InventoryScope> CURRENT = new ThreadLocal<>();

    private InventoryScopeContext() {
    }

    public static InventoryScope current() {
        InventoryScope scope = CURRENT.get();
        return scope == null ? InventoryScope.INVENTORY : scope;
    }

    static void set(InventoryScope scope) {
        CURRENT.set(scope);
    }

    static void clear() {
        CURRENT.remove();
    }
}
