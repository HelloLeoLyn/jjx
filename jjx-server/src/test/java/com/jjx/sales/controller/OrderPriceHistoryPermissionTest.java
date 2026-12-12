package com.jjx.sales.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class OrderPriceHistoryPermissionTest {
    @Test
    void priceHistoryUsesDedicatedPermission() throws Exception {
        SaCheckPermission permission = OrderController.class
                .getMethod("priceHistory", Long.class, Integer.class, Integer.class)
                .getAnnotation(SaCheckPermission.class);
        assertArrayEquals(new String[]{"sales:order:price-history"}, permission.value());
    }
}
