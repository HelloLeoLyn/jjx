package com.jjx.common.context;

/**
 * 工程图片维护上下文：仅在「图片库专用」保存草稿时设置。
 * 用于让 engineering:drawing:edit 在 work_spec 来源上跳过 product:edit / product:view 的二次校验，
 * 不放宽其它入口；请求结束必须 clear。
 */
public final class ImageMaintenanceContext {
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);

    private ImageMaintenanceContext() {
    }

    public static void begin() {
        ACTIVE.set(true);
    }

    public static void end() {
        ACTIVE.remove();
    }

    public static boolean active() {
        return Boolean.TRUE.equals(ACTIVE.get());
    }
}
