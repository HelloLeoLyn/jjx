package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 档案、选择与调墨写入共用的色号身份归一。 */
public final class ColorCode {
    private ColorCode() {}
    public static final String DICTIONARY="engineering_color";
    public static String normalize(String value) {
        return value==null?"":value.trim().replaceAll("\\s+"," ").toUpperCase(Locale.ROOT)
                .replaceFirst("(\\d)\\s+([CU])$","$1$2");
    }
    /** 色组数组：优新 ext_data.groups，缺失时兼容旧 remark 单值，不按分隔符拆字符串。 */
    public static List<String> groups(JsonNode ext, String legacyGroup) {
        JsonNode node=ext==null?null:ext.get("groups");
        if(node!=null && node.isArray()) {
            List<String> result=new ArrayList<>();
            for(JsonNode item:node) {
                String group=item.asText("").trim();
                if(!group.isEmpty() && !result.contains(group)) result.add(group);
            }
            return result;
        }
        String legacy=Objects.toString(legacyGroup,"").trim();
        return legacy.isEmpty()?List.of():new ArrayList<>(List.of(legacy));
    }
}
