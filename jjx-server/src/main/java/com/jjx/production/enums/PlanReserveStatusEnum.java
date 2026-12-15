package com.jjx.production.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/** 生产计划生成后成品预留/原料占用的汇总状态（dev-20261215-004）。 */
@Getter
@AllArgsConstructor
public enum PlanReserveStatusEnum {
    UNOCCUPIED("UNOCCUPIED", "未占用"),
    PARTIAL("PARTIAL", "部分占用"),
    OCCUPIED("OCCUPIED", "已占用"),
    FAILED("FAILED", "占用失败");

    private final String code;
    private final String label;
}
