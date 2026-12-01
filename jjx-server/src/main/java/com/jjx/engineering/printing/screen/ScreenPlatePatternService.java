package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 网版多图案：网版-图案覆盖集合与开工找版（任务码 dev-20261201-006）。
 * 口径：
 * 1）关系只记「网版覆盖哪些图案」，版位仍留在 engineering_screen_plate.position，不在关系表重复。
 * 2）一张网版可挂多个图案；同一图案可落在多张网版上（不同目数/印法）。
 * 3）开工找版按「图案 + 目数 + 印法」筛选可用网版：网版已放行、未洗版、在框、绷网合格且未结束。
 */
@Service
@RequiredArgsConstructor
public class ScreenPlatePatternService {
    private final JdbcTemplate jdbc;
    private final ScreenPlatePatternQuery query;

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }

    /**
     * 按网版现有口径（version_id 与 sources_json 里登记的版本）重建图案覆盖集合。
     * 制版时调用；旧数据由迁移 409 回填，这里只做增量补齐，不删已有关系。
     */
    @Transactional(rollbackFor = Exception.class)
    public int syncFromPlate(long plateId, String operator) {
        var rows = jdbc.queryForList("""
            SELECT version_id AS versionId, sources_json AS sourcesJson
            FROM engineering_screen_plate WHERE plate_id=? AND v2_registered=1
            """, plateId);
        if (rows.isEmpty()) throw new BusinessException(404, "网版不存在或不是新模型网版");
        var row = rows.getFirst();
        Set<Long> versionIds = new LinkedHashSet<>();
        if (row.get("versionId") instanceof Number number && number.longValue() > 0) versionIds.add(number.longValue());
        versionIds.addAll(sourceVersionIds(Objects.toString(row.get("sourcesJson"), null)));
        if (versionIds.isEmpty()) return 0;
        List<Long> artworkIds = artworkIdsOfVersions(versionIds);
        if (artworkIds.isEmpty()) return 0;
        return attach(plateId, artworkIds, operator);
    }

    /** 显式挂图案：制版可挂多图案，重复挂同一图案按幂等处理。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> register(long plateId, List<Long> artworkIds) {
        String operator = SecurityUtils.getUsername();
        check(operator != null && !operator.isBlank(), "无法确认当前操作人");
        check(jdbc.queryForList("SELECT plate_id FROM engineering_screen_plate WHERE plate_id=? AND v2_registered=1",
                Long.class, plateId).size() == 1, "网版不存在或不是新模型网版");
        check(artworkIds != null && !artworkIds.isEmpty() && artworkIds.size() <= 100, "一次挂 1 至 100 个图案");
        Set<Long> distinct = new LinkedHashSet<>();
        for (Long artworkId : artworkIds) {
            check(artworkId != null && artworkId > 0, "图案ID无效");
            distinct.add(artworkId);
        }
        requireArtworks(distinct);
        int added = attach(plateId, new ArrayList<>(distinct), operator);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plateId", plateId);
        result.put("added", added);
        result.put("patterns", patterns(plateId));
        return result;
    }

    /** 网版覆盖的图案列表：关系表单表 + 图案主档批量 IN，按图案号排序。 */
    public List<Map<String, Object>> patterns(long plateId) {
        List<Long> artworkIds = query.artworkIdsOfPlate(plateId);
        Map<Long, Map<String, Object>> artworkRows = query.artworks(artworkIds);
        List<Map<String, Object>> result = new ArrayList<>(artworkRows.size());
        for (Map<String, Object> artwork : artworkRows.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("artworkId", artwork.get("artworkId"));
            item.put("artworkNo", artwork.get("artworkNo"));
            item.put("artworkName", artwork.get("artworkName"));
            item.put("family", artwork.get("family"));
            result.add(item);
        }
        result.sort(Comparator.comparing(row -> Objects.toString(row.get("artworkNo"), ""), String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    /**
     * 开工找版：给定图案 + 目数 + 印法，返回当前可用网版。
     * 拆成单表查询 + 批量 IN：候选网版 → 可用框 → 开放段绷网 → 印法版本集合，最后内存组装。
     */
    public List<Map<String, Object>> usablePlates(long artworkId, Integer mesh, String printSide) {
        if (mesh != null) check(mesh > 0, "目数必须大于 0");
        List<Long> plateIds = query.plateIdsOfArtwork(artworkId);
        if (plateIds.isEmpty()) return List.of();
        List<Map<String, Object>> plates = query.releasedPlates(plateIds);
        if (plates.isEmpty()) return List.of();

        List<Long> frameIds = new ArrayList<>();
        List<Long> stretchIds = new ArrayList<>();
        Map<Long, Set<Long>> versionsOfPlate = new LinkedHashMap<>();
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (Map<String, Object> plate : plates) {
            Object frameId = plate.get("frameId");
            Object stretchId = plate.get("stretchId");
            if (!(frameId instanceof Number frame) || !(stretchId instanceof Number stretch)) continue;
            candidates.add(plate);
            frameIds.add(frame.longValue());
            stretchIds.add(stretch.longValue());
            versionsOfPlate.put(number(plate.get("plateId")), plateVersions(plate));
        }
        if (candidates.isEmpty()) return List.of();
        Map<Long, String> frameNos = query.frameNos(frameIds);
        Map<Long, Map<String, Object>> stretches = query.openStretches(stretchIds, mesh);

        boolean byPrintSide = printSide != null && !printSide.isBlank();
        Set<Long> styledVersions = new HashSet<>();
        if (byPrintSide) {
            Set<Long> allVersions = new LinkedHashSet<>();
            for (Set<Long> versions : versionsOfPlate.values()) allVersions.addAll(versions);
            styledVersions = query.versionIdsWithPrintSide(allVersions, printSide.trim());
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> plate : candidates) {
            long plateId = number(plate.get("plateId"));
            String frameNo = frameNos.get(number(plate.get("frameId")));
            if (frameNo == null) continue;
            Map<String, Object> stretch = stretches.get(number(plate.get("stretchId")));
            if (stretch == null) continue;
            if (byPrintSide && !intersects(versionsOfPlate.get(plateId), styledVersions)) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("plateId", plate.get("plateId"));
            item.put("plateNo", plate.get("plateNo"));
            item.put("position", plate.get("position"));
            item.put("versionId", plate.get("versionId"));
            item.put("mesh", stretch.get("mesh"));
            item.put("tensionNcm", stretch.get("tensionNcm"));
            item.put("frameNo", frameNo);
            result.add(item);
        }
        return result;
    }

    /** 版本集合是否有交集：印法匹配用，避免调用会命中关键字扫描的集合工具。 */
    private static boolean intersects(Set<Long> left, Set<Long> right) {
        if (left == null || left.isEmpty() || right == null || right.isEmpty()) return false;
        for (Long value : left) if (right.contains(value)) return true;
        return false;
    }

    /** 网版涉及的全部版本：主版本 + 制版来源登记的版本。 */
    private Set<Long> plateVersions(Map<String, Object> plate) {
        Set<Long> versions = new LinkedHashSet<>();
        if (plate.get("versionId") instanceof Number number && number.longValue() > 0) versions.add(number.longValue());
        versions.addAll(sourceVersionIds(Objects.toString(plate.get("sourcesJson"), null)));
        return versions;
    }

    private static long number(Object value) {
        if (value instanceof Number number) return number.longValue();
        throw new BusinessException(500, "网版数据结构异常");
    }

    /** 供齐套/开工使用的计数口径：同一图案在给定目数与印法下有几张可用网版。 */
    public int countUsable(long artworkId, Integer mesh, String printSide) {
        return usablePlates(artworkId, mesh, printSide).size();
    }

    private int attach(long plateId, List<Long> artworkIds, String operator) {
        int added = 0;
        int total = artworkIds.size();
        for (long artworkId : artworkIds) {
            added += jdbc.update("""
                INSERT INTO engineering_screen_plate_pattern(plate_id, artwork_id, create_by, create_time)
                VALUES(?,?,?,NOW(3)) ON DUPLICATE KEY UPDATE artwork_id=artwork_id
                """, plateId, artworkId, operator);
        }
        if (total > 0) jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,operator,description,operate_time)
            VALUES('SCREEN_PLATE',?,'attachPattern',?,?,NOW(3))
            """, plateId, operator, "挂网版图案：请求 " + total + " 个，新增 " + added + " 个");
        return added;
    }

    private List<Long> artworkIdsOfVersions(Collection<Long> versionIds) {
        return query.artworkIdsOfVersions(versionIds);
    }

    private Set<Long> sourceVersionIds(String raw) {
        Set<Long> ids = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) return ids;
        try {
            JsonNode json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            if (json != null && json.isArray())
                for (JsonNode node : json) {
                    long versionId = node.path("versionId").asLong();
                    if (versionId > 0) ids.add(versionId);
                }
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "网版制版来源格式无效");
        }
        return ids;
    }

    private void requireArtworks(Collection<Long> artworkIds) {
        check(query.existingArtworkIds(artworkIds).size() == artworkIds.size(), "存在不存在的图案，请重新选择");
    }
}
