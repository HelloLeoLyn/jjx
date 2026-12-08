package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 新建菲林色号历史油墨读模型（任务码 dev-20261208-125）。
 * 按色号精确匹配 ink_usage，再按 batch 联 ink_batch 取罐号与最近使用时间；
 * 原料名按 batch 主键批量 IN 读 ink_batch_material（单表查询，不跨聚合 JOIN）。
 * 油墨按罐内原料逐条展开（无原料行时回退罐号），同一油墨只保留最近一次，最多返回 5 条；无记录返回空列表。
 */
@Repository
@RequiredArgsConstructor
public class FilmInkHistoryQuery {
    /** 先取最近用过的若干个罐，再按油墨去重；足够覆盖重复用料又不会全表拉取。 */
    private static final int BATCH_SCAN_LIMIT = 50;

    private final JdbcTemplate jdbc;

    public List<Map<String, Object>> recentByColor(String colorNo, int limit) {
        if (colorNo == null) return List.of();
        String color = colorNo.trim();
        if (color.isEmpty() || color.length() > 100) return List.of();
        int max = Math.max(1, Math.min(limit, 10));
        List<Map<String, Object>> batches = jdbc.queryForList("""
                SELECT b.batch_id AS batchId, b.tank_no AS tankNo,
                       DATE_FORMAT(MAX(u.used_at), '%Y-%m-%d %H:%i') AS usedAt
                  FROM ink_usage u
                  JOIN ink_batch b ON b.batch_id = u.batch_id
                 WHERE u.color_no = ?
                 GROUP BY b.batch_id, b.tank_no
                 ORDER BY usedAt DESC
                 LIMIT ?
                """, color, BATCH_SCAN_LIMIT);
        if (batches.isEmpty()) return List.of();

        List<Long> batchIds = new ArrayList<>(batches.size());
        for (Map<String, Object> batch : batches) batchIds.add(((Number) batch.get("batchId")).longValue());
        Map<Long, List<String>> materials = new HashMap<>();
        jdbc.query("SELECT batch_id, material_name FROM ink_batch_material WHERE batch_id IN ("
                        + marks(batchIds.size()) + ") ORDER BY batch_id, line_no",
                rs -> {
                    String name = rs.getString(2);
                    if (name == null || name.isBlank()) return;
                    materials.computeIfAbsent(rs.getLong(1), key -> new ArrayList<>()).add(name.trim());
                }, batchIds.toArray());

        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        drain:
        for (Map<String, Object> batch : batches) {
            long batchId = ((Number) batch.get("batchId")).longValue();
            List<String> names = materials.get(batchId);
            if (names == null || names.isEmpty()) names = List.of(String.valueOf(batch.get("tankNo")));
            for (String inkNo : names) {
                if (inkNo == null || inkNo.isBlank() || unique.containsKey(inkNo)) continue;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("batchId", batchId);
                item.put("tankNo", batch.get("tankNo"));
                item.put("inkNo", inkNo);
                item.put("usedAt", batch.get("usedAt"));
                unique.put(inkNo, item);
                if (unique.size() >= max) break drain;
            }
        }
        return new ArrayList<>(unique.values());
    }

    private static String marks(int size) {
        return String.join(",", Collections.nCopies(size, "?"));
    }
}
