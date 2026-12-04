package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 网框/网版详情：框详情合并展示该框下的网版动作；动作与说明转成可读文案（dev-20261204-011）。 */
@Component
@RequiredArgsConstructor
class ScreenView {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, String> FRAME_ACTION = Map.ofEntries(
            Map.entry("create", "新建网框"), Map.entry("edit", "编辑网框"), Map.entry("remark", "编辑备注"),
            Map.entry("stretch", "绷网"), Map.entry("maintain", "转维护"), Map.entry("resume", "恢复可用"),
            Map.entry("scrap", "报废网框"), Map.entry("clean", "清洁"));
    private static final Map<String, String> PLATE_ACTION = Map.ofEntries(
            Map.entry("create", "制版"), Map.entry("release", "检验放行"), Map.entry("fail", "检验不合格"),
            Map.entry("wash", "洗版"), Map.entry("scrap", "报废网版"));
    private static final String HISTORY_SELECT = """
            select m.maintenance_id maintenanceId,m.action_type actionType,m.before_status beforeStatus,
                   m.after_status afterStatus,m.description,m.operator,m.operate_time operateTime,
                   m.resource_type resourceType,m.resource_id resourceId,m.result_snapshot resultSnapshot
              from engineering_resource_maintenance m
            """;

    private final ScreenRepository repo;

    @Transactional(readOnly = true)
    public Map<String, Object> get(boolean frame, long id) {
        var result = frame ? repo.frame(id, false) : repo.plate(id, false);
        Map<Long, Map<String, Object>> plates = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> stretches = new LinkedHashMap<>();
        if (frame) {
            var stretchRows = repo.queryForList("""
                select stretch_id stretchId,stretch_no stretchNo,mesh,tension_n_cm tensionNcm,material,qualified,
                stretch_time stretchTime,end_time endTime from print_frame_stretch where frame_id=? order by stretch_id desc
                """, id);
            result.put("stretches", stretchRows);
            result.put("stretchId", stretchRows.isEmpty() || stretchRows.getFirst().get("endTime") != null
                    ? null : stretchRows.getFirst().get("stretchId"));
            for (var stretch : stretchRows) stretches.put(number(stretch.get("stretchId")), stretch);
            for (var plate : repo.queryForList("""
                    select plate_id plateId,plate_no plateNo,position,sources_json sourcesJson
                      from engineering_screen_plate where frame_id=?
                    """, id)) plates.put(number(plate.get("plateId")), plate);
            var current = repo.queryForList("select plate_id from engineering_screen_plate where occupied_frame_id=?", Long.class, id);
            result.put("plateId", current.isEmpty() ? null : current.getFirst());
        } else {
            plates.put(number(result.get("plateId")), result);
        }
        List<Map<String, Object>> history = frame
                ? repo.queryForList(HISTORY_SELECT + """
                    where (m.resource_type='SCREEN_FRAME' and m.resource_id=?)
                       or (m.resource_type='SCREEN_PLATE' and m.resource_id in (
                           select plate_id from engineering_screen_plate where frame_id=?))
                    order by m.operate_time,m.maintenance_id
                    """, id, id)
                : repo.queryForList(HISTORY_SELECT + """
                    where m.resource_type='SCREEN_PLATE' and m.resource_id=?
                    order by m.operate_time,m.maintenance_id
                    """, id);
        enrich(history, Objects.toString(result.get("frameNo"), null), stretches, plates);
        result.put("history", history);
        return result;
    }

    /** 动作转中文；说明为空时补摘要（制版写版号/位置/样式数，绷网写编号/目数/张力）。 */
    private void enrich(List<Map<String, Object>> history, String frameNo,
                        Map<Long, Map<String, Object>> stretches, Map<Long, Map<String, Object>> plates) {
        for (var row : history) {
            boolean plate = "SCREEN_PLATE".equals(Objects.toString(row.get("resourceType"), ""));
            String action = Objects.toString(row.get("actionType"), "");
            String label = (plate ? PLATE_ACTION : FRAME_ACTION).getOrDefault(action, action);
            long resourceId = number(row.get("resourceId"));
            Map<String, Object> plateInfo = plate ? plates.get(resourceId) : null;
            String plateNo = plateInfo == null ? null : Objects.toString(plateInfo.get("plateNo"), null);
            String name = plate ? (plateNo == null ? "网版#" + resourceId : plateNo) : frameNo;
            row.put("actionLabel", label);
            row.put("resourceName", name);
            String description = Objects.toString(row.get("description"), "").trim();
            if (description.isEmpty()) {
                if (plate && "create".equals(action) && plateInfo != null) {
                    description = "制版 " + name
                            + " · 位置 " + Objects.toString(plateInfo.get("position"), "-")
                            + " · " + styleCount(plateInfo.get("sourcesJson")) + " 个样式";
                } else if (!plate && "stretch".equals(action)) {
                    Long stretchId = jsonLong(row.get("resultSnapshot"), "stretchId");
                    Map<String, Object> stretch = stretchId == null ? null : stretches.get(stretchId);
                    description = stretch == null ? label
                            : "绷网 " + Objects.toString(stretch.get("stretchNo"), "")
                            + "（" + Objects.toString(stretch.get("mesh"), "-") + "目 / "
                            + Objects.toString(stretch.get("tensionNcm"), "-") + " N/cm）";
                } else {
                    description = label + (name == null || name.isBlank() ? "" : " " + name);
                }
            }
            row.put("description", description);
            row.remove("resultSnapshot");
        }
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private Long jsonLong(Object raw, String field) {
        if (raw == null) return null;
        try {
            JsonNode node = JSON.readTree(raw.toString());
            return node.has(field) && node.get(field).isNumber() ? node.get(field).asLong() : null;
        } catch (Exception error) {
            return null;
        }
    }

    /** 版来源覆盖的样式数（去重）；来源缺失时返回 0。 */
    private int styleCount(Object raw) {
        if (raw == null) return 0;
        try {
            JsonNode sources = JSON.readTree(raw.toString());
            Set<Long> ids = new HashSet<>();
            if (sources.isArray()) for (JsonNode source : sources)
                for (JsonNode style : source.path("styles")) ids.add(style.path("styleId").asLong());
            return ids.size();
        } catch (Exception error) {
            return 0;
        }
    }
}
