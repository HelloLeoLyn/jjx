package com.jjx.production.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 生产计划资源校验中的本单齐套状态（dev-20261215-004）。 */
@Getter
@AllArgsConstructor
public enum PlanKitStatusEnum {
    UNCHECKED("UNCHECKED", "未检查"),
    READY("READY", "已齐套"),
    SHORTAGE("SHORTAGE", "缺料"),
    FAILED("FAILED", "检查失败");

    private final String code;
    private final String label;
}
