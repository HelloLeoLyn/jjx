package com.jjx.engineering.printing.screen;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** 网框详情历史合并框/版动作并补可读说明（任务码 dev-20261204-011）。 */
class ScreenViewHistoryTest {

    private Map<String, Object> row(Object... pairs) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) row.put(String.valueOf(pairs[i]), pairs[i + 1]);
        return row;
    }

    @SuppressWarnings("unchecked")
    @Test
    void frameHistoryMergesPlateActionsAndEnrichesDescriptions() {
        Map<String, Object> frame = row("frameId", 1L, "frameNo", "A001", "status", "READY", "revision", 1, "remark", null);
        List<Map<String, Object>> stretches = List.of(row(
                "stretchId", 1L, "stretchNo", "A001-BW-001", "mesh", 200, "tensionNcm", "5.00",
                "material", "TES", "qualified", 1, "stretchTime", null, "endTime", null));
        List<Map<String, Object>> plates = List.of(row(
                "plateId", 1L, "plateNo", "A001-261204-01", "position", "面板",
                "sourcesJson", "[{\"styles\":[{\"styleId\":1},{\"styleId\":2}]}]"));
        List<Map<String, Object>> history = List.of(
                row("maintenanceId", 18L, "actionType", "create", "resourceType", "SCREEN_FRAME", "resourceId", 1L,
                        "description", null),
                row("maintenanceId", 19L, "actionType", "stretch", "resourceType", "SCREEN_FRAME", "resourceId", 1L,
                        "description", null, "resultSnapshot", "{\"stretchId\":1}"),
                row("maintenanceId", 20L, "actionType", "create", "resourceType", "SCREEN_PLATE", "resourceId", 1L,
                        "description", null, "resultSnapshot", "{\"plateId\":1}"),
                row("maintenanceId", 23L, "actionType", "release", "resourceType", "SCREEN_PLATE", "resourceId", 1L,
                        "description", "确认", "resultSnapshot", "{\"plateId\":1}"),
                row("maintenanceId", 25L, "actionType", "wash", "resourceType", "SCREEN_PLATE", "resourceId", 1L,
                        "description", "测试", "resultSnapshot", "{\"plateId\":1}"));
        var repo = new ScreenRepository(null) {
            @Override
            Map<String, Object> frame(long id, boolean lock) {
                return frame;
            }

            @Override
            public List<Map<String, Object>> queryForList(String sql, Object... args) {
                if (sql.contains("engineering_resource_maintenance")) return history;
                if (sql.contains("print_frame_stretch")) return stretches;
                if (sql.contains("select plate_id plateId")) return plates;
                return List.of();
            }

            @Override
            public <T> List<T> queryForList(String sql, Class<T> type, Object... args) {
                if (sql.contains("occupied_frame_id")) return List.of((T) Long.valueOf(1L));
                return List.of();
            }
        };

        var result = new ScreenView(repo).get(true, 1);
        var rows = (List<Map<String, Object>>) result.get("history");
        assertEquals(5, rows.size());
        assertEquals("新建网框", rows.get(0).get("actionLabel"));
        assertEquals("新建网框 A001", rows.get(0).get("description"));
        assertEquals("A001", rows.get(0).get("resourceName"));
        assertEquals("绷网", rows.get(1).get("actionLabel"));
        assertEquals("绷网 A001-BW-001（200目 / 5.00 N/cm）", rows.get(1).get("description"));
        assertEquals("制版", rows.get(2).get("actionLabel"));
        assertEquals("制版 A001-261204-01 · 位置 面板 · 2 个样式", rows.get(2).get("description"));
        assertEquals("A001-261204-01", rows.get(2).get("resourceName"));
        assertEquals("检验放行", rows.get(3).get("actionLabel"));
        assertEquals("确认", rows.get(3).get("description"));
        assertEquals("洗版", rows.get(4).get("actionLabel"));
        assertEquals("测试", rows.get(4).get("description"));
    }
}
