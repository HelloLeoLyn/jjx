package com.jjx.inventory.master;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 物料颜色文本列表（dev-20261217-012）。
 * inventory_material.color 存字典标签的 JSON 数组，例如 ["红","黄绿"]；
 * 兼容历史单值/字典代码，读取时统一解析，展示和命名用“+”连接。
 */
public final class MaterialColorList {
    public static final int MAX_COLORS = 5;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String INPUT_SEPARATORS = "[+、,，;；]";

    private MaterialColorList() { }

    /** 读取已存值：只认 JSON 数组或单个旧值，不再拆分旧组合标签。 */
    public static List<String> parseStored(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String text = raw.trim();
        if (text.startsWith("[")) {
            try {
                List<String> parsed = MAPPER.readValue(text, new TypeReference<List<String>>() { });
                return parsed.stream().filter(java.util.Objects::nonNull).map(String::trim)
                        .filter(item -> !item.isEmpty()).toList();
            } catch (Exception ignored) {
                return List.of(text);
            }
        }
        return List.of(text);
    }

    /** 新输入（表单/导入）：接受 JSON 数组，或“红+黄绿”“红,黄绿”等分隔文本。 */
    public static List<String> parseInput(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String text = raw.trim();
        if (text.startsWith("[")) return parseStored(text);
        return Arrays.stream(text.split(INPUT_SEPARATORS))
                .map(String::trim).filter(item -> !item.isEmpty()).toList();
    }

    /** 输入值转为规范标签列表：字典代码转显示名、去重、按字典顺序排列。 */
    public static List<String> resolveInput(String raw, List<MaterialMasterCatalog.DictionaryOption> options) {
        return normalize(parseInput(raw), options);
    }

    /** 已存值转为规范标签列表；兼容历史字典代码。 */
    public static List<String> resolveStored(String raw, List<MaterialMasterCatalog.DictionaryOption> options) {
        return normalize(parseStored(raw), options);
    }

    private static List<String> normalize(List<String> items, List<MaterialMasterCatalog.DictionaryOption> options) {
        Map<String, String> codeToLabel = new LinkedHashMap<>();
        Map<String, Integer> labelOrder = new LinkedHashMap<>();
        if (options != null) {
            int index = 0;
            for (MaterialMasterCatalog.DictionaryOption option : options) {
                if (option == null) continue;
                codeToLabel.put(option.code(), option.label());
                labelOrder.putIfAbsent(option.label(), index++);
            }
        }
        LinkedHashSet<String> labels = new LinkedHashSet<>();
        for (String item : items) {
            if (item == null) continue;
            String value = item.trim();
            if (value.isEmpty()) continue;
            labels.add(codeToLabel.getOrDefault(value, value));
        }
        List<String> sorted = new ArrayList<>(labels);
        sorted.sort(Comparator.comparingInt(label -> labelOrder.getOrDefault(label, Integer.MAX_VALUE)));
        return sorted;
    }

    public static String write(List<String> labels) {
        if (labels == null || labels.isEmpty()) return null;
        try {
            return MAPPER.writeValueAsString(labels);
        } catch (Exception e) {
            throw new BusinessException("颜色列表保存失败");
        }
    }

    /** 展示/命名文本：标签按固定顺序用“+”连接。 */
    public static String display(String raw, List<MaterialMasterCatalog.DictionaryOption> options) {
        return String.join("+", resolveStored(raw, options));
    }

    /** 不依赖字典的展示文本；用于命名规则的回退值。 */
    public static String displayStored(String raw) {
        return String.join("+", parseStored(raw));
    }

    /** 判重/比较用的规范化文本，历史单值与 JSON 列表在这里对齐。 */
    public static String canonical(String raw) {
        return write(parseStored(raw));
    }
}
