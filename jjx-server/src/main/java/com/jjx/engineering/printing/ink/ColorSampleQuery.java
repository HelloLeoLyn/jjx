package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 色卡只读查询（读模型）：色号字典 engineering_color + ext_data.hex/book/source/groups。
 *
 * 色卡体系（RAL/Pantone/客户色卡）不另建表：色号本身就是字典项，
 * 屏幕色值放字典项 ext_data.hex，色组放 ext_data.groups，由色号档案页维护，避免第二真源。
 */
@Repository
@RequiredArgsConstructor
public class ColorSampleQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /** 按色号/名称/色组/色卡/色值模糊匹配；只返回启用档案，keyword 为空取全部（按字典排序）。 */
    public List<Map<String, Object>> list(String keyword, int limit) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT item_value, label, remark, ext_data FROM sys_dict_item " +
                        "WHERE dict_code = 'engineering_color' AND is_active = 1 AND deleted = 0 " +
                        "ORDER BY sort_order, item_value",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("code", ColorArchiveService.codeText(rs.getString("item_value")));
                    row.put("label", rs.getString("label"));
                    JsonNode ext = parseExt(rs.getString("ext_data"));
                    row.put("groups", ColorCode.groups(ext, rs.getString("remark")));
                    row.put("hex", validHex(text(ext, "hex")));
                    row.put("book", text(ext, "book"));
                    row.put("source", text(ext, "source"));
                    return row;
                });
        if (!kw.isEmpty()) {
            rows.removeIf(row -> !matches(row, kw));
        }
        return rows.size() > limit ? rows.subList(0, limit) : rows;
    }

    /** 调墨写入前锁定可用档案；停用与建批互斥，不允许任意文本冒充色号。 */
    static String requireActive(org.springframework.jdbc.core.JdbcTemplate jdbc,String raw) {
        String code=ColorCode.normalize(raw);
        var values=jdbc.queryForList("SELECT item_value FROM sys_dict_item WHERE dict_code=? AND is_active=1 AND deleted=0 AND tenant_id=1 FOR SHARE",String.class,ColorCode.DICTIONARY);
        if(code.isBlank() || values.stream().noneMatch(value->ColorCode.normalize(value).equals(code)))
            throw new com.jjx.common.exception.BusinessException("请选择已建档且启用的色号；可到油墨管理的色号页建档");
        return code;
    }

    private static boolean matches(Map<String, Object> row, String kw) {
        for (Object value : row.values()) {
            if (value instanceof Iterable<?> items) {
                for (Object item : items) {
                    if (item != null && String.valueOf(item).toLowerCase(Locale.ROOT).contains(kw)) {
                        return true;
                    }
                }
            } else if (value != null && String.valueOf(value).toLowerCase(Locale.ROOT).contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private JsonNode parseExt(String extData) {
        if (extData == null || extData.isBlank()) {
            return null;
        }
        try {
            JsonNode node = json.readTree(extData);
            return node != null && node.isObject() ? node : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String text(JsonNode ext, String field) {
        if (ext == null) {
            return null;
        }
        String value = ext.path(field).asText("").trim();
        return value.isEmpty() ? null : value;
    }

    /** 只认 #RRGGBB；缺失或格式异常返回 null，前端显示为未设色。 */
    private static String validHex(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.matches("^#[0-9A-Fa-f]{6}$") ? raw.toUpperCase(Locale.ROOT) : null;
    }
}
