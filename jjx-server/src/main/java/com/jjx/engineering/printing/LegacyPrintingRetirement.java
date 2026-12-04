package com.jjx.engineering.printing;

import com.jjx.common.exception.BusinessException;

/** 旧印刷模型已退役；禁止通过内部调用重新读写旧表。 */
public final class LegacyPrintingRetirement {
    private LegacyPrintingRetirement() {}
    public static void reject() {
        throw error();
    }
    public static BusinessException error() {
        return new BusinessException(410, "旧印刷模型已退役，请使用菲林档案、样式与实体底片入口");
    }
}
