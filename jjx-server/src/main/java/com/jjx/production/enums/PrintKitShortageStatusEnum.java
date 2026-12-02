package com.jjx.production.enums;

/** 对应前端 PrintKitShortageStatusEnum 及 print_kit_shortage.status。 */
public enum PrintKitShortageStatusEnum {
    OPEN(0), CLOSED(1);
    private final int code;
    PrintKitShortageStatusEnum(int code){this.code=code;}
    public int getCode(){return code;}
}
