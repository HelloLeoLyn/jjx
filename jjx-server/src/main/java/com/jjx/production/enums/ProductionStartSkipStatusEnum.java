package com.jjx.production.enums;

/** 开工跳过审核状态；使用标记独立于审核结论，历史结论不覆盖。 */
public enum ProductionStartSkipStatusEnum {
    PENDING(0), APPROVED(1), REJECTED(2);
    private final int value;
    ProductionStartSkipStatusEnum(int value) { this.value = value; }
    public int getValue() { return value; }
    public boolean matches(Integer value) { return Integer.valueOf(this.value).equals(value); }
}
