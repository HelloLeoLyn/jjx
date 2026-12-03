package com.jjx.production.printing.kit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.StyleRefs;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** 样式停用阶段二（dev-20261203-021）：开工前校验规范快照引用的样式未被停用，齐套给提示不阻断。 */
@Service
@RequiredArgsConstructor
public class StyleGateService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /** 引用已停用样式的提示；快照缺失或解析失败时不返回（保持既有开工行为）。 */
    public List<String> disabledStyleWarnings(long orderId) {
        List<Long> versions = jdbc.queryForList(
                "SELECT work_spec_version_id FROM production_order WHERE order_id=?", Long.class, orderId);
        if (versions.isEmpty() || versions.getFirst() == null) return List.of();
        List<String> snapshots = jdbc.queryForList("""
                SELECT snapshot_json FROM product_work_spec_item
                WHERE spec_version_id=? AND resource_type='DOCSET_JSON'
                """, String.class, versions.getFirst());
        if (snapshots.size() != 1 || snapshots.getFirst() == null) return List.of();
        JsonNode snapshot;
        try {
            snapshot = json.readTree(snapshots.getFirst());
        } catch (Exception error) {
            return List.of();
        }
        Set<Long> ids = StyleRefs.styleIds(snapshot);
        Set<String> nos = StyleRefs.styleNos(snapshot);
        if (ids.isEmpty() && nos.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder("SELECT style_no, name FROM style WHERE status='DISABLED' AND (1=0");
        List<Object> args = new ArrayList<>();
        if (!ids.isEmpty()) {
            sql.append(" OR style_id IN (").append(marks(ids.size())).append(")");
            args.addAll(ids);
        }
        if (!nos.isEmpty()) {
            sql.append(" OR style_no IN (").append(marks(nos.size())).append(")");
            args.addAll(nos);
        }
        sql.append(")");
        List<String> messages = new ArrayList<>();
        for (var row : jdbc.queryForList(sql.toString(), args.toArray())) {
            String styleNo = String.valueOf(row.get("style_no"));
            String name = row.get("name") == null ? "" : String.valueOf(row.get("name"));
            messages.add("样式 " + styleNo + (name.isBlank() ? "" : "（" + name + "）") + " 已停用");
        }
        return messages;
    }

    /** 开工闸：引用了停用样式直接阻断。 */
    public void requireActiveStyles(long orderId) {
        List<String> messages = disabledStyleWarnings(orderId);
        if (!messages.isEmpty())
            throw new BusinessException(409, "规范引用的样式已停用，不能开工：" + String.join("；", messages)
                    + "。请重做规范或换用替代样式后再开工");
    }

    private static String marks(int size) {
        return String.join(",", Collections.nCopies(size, "?"));
    }
}
