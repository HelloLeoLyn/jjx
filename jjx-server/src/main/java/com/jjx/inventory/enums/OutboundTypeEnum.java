package com.jjx.inventory.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 出库类型枚举
 */
@Getter
@AllArgsConstructor
public enum OutboundTypeEnum {

    PRODUCTION("production", "生产领料"),
    SAMPLE("sample", "打样领料"),
    SALES("sales", "销售出库"),
    SALES_SHIP("SALES_SHIP", "销售发货出库"),
    RETURN("return", "退货出库"),
    SCRAP("scrap", "报废出库"),
    TRANSFER("transfer", "调拨出库"),
    ADJUST("adjust", "盘亏出库"),
    /** dev-20261216-008：油墨调配保存自动生成的原料出库（来源 source_type=ink_batch）。 */
    INK_RAW("ink_raw", "油墨原料领用");

    private final String code;
    private final String label;

    public static OutboundTypeEnum getByCode(String code) {
        for (OutboundTypeEnum value : values()) {
            if (value.getCode().equals(code)) {
                return value;
            }
        }
        return null;
    }

}
