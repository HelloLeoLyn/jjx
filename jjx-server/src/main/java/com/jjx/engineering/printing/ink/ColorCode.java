package com.jjx.engineering.printing.ink;

import java.util.Locale;

/** 档案、选择与调墨写入共用的色号身份归一。 */
public final class ColorCode {
    private ColorCode() {}
    public static final String DICTIONARY="engineering_color";
    public static String normalize(String value) {
        return value==null?"":value.trim().replaceAll("\\s+"," ").toUpperCase(Locale.ROOT)
                .replaceFirst("(\\d)\\s+([CU])$","$1$2");
    }
}
