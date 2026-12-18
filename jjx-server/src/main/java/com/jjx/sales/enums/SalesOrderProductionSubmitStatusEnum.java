package com.jjx.sales.enums;

import lombok.Getter;

/** 销售订单提交生产状态（dev-20261217-021）。 */
@Getter
public enum SalesOrderProductionSubmitStatusEnum {
    NOT_SUBMITTED(0, "未提交生产"),
    SUBMITTED(1, "已提交生产");

    private final Integer value;
    private final String label;

    SalesOrderProductionSubmitStatusEnum(Integer value, String label) {
        this.value = value;
        this.label = label;
    }

    public static SalesOrderProductionSubmitStatusEnum getByValue(Integer value) {
        for (SalesOrderProductionSubmitStatusEnum item : values()) {
            if (item.value.equals(value)) return item;
        }
        return null;
    }

    public static boolean isSubmitted(Integer value) {
        return SUBMITTED.value.equals(value);
    }
}
