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

    /** 网版覆盖的图案列表。 */
    public List<Map<String, Object>> patterns(long plateId) {
        return jdbc.queryForList("""
            SELECT pp.artwork_id AS artworkId, a.artwork_no AS artworkNo, a.name AS artworkName, a.family
            FROM engineering_screen_plate_pattern pp JOIN print_artwork a ON a.artwork_id=pp.artwork_id
            WHERE pp.plate_id=? ORDER BY a.artwork_no
            """, plateId);
    }

    /**
     * 开工找版：给定图案 + 目数 + 印法，返回当前可用网版。
     * 印法取自版本样式（print_style.print_side），单版本与多来源版本都参与匹配。
     */
    public List<Map<String, Object>> usablePlates(long artworkId, Integer mesh, String printSide) {
        List<Object> args = new ArrayList<>();
        args.add(artworkId);
        StringBuilder sql = new StringBuilder("""
            SELECT p.plate_id AS plateId, p.plate_no AS plateNo, p.position, p.version_id AS versionId,
                   s.mesh, s.tension_n_cm AS tensionNcm, f.frame_no AS frameNo
            FROM engineering_screen_plate_pattern pp
            JOIN engineering_screen_plate p ON p.plate_id=pp.plate_id AND p.v2_registered=1
                 AND p.status='RELEASED' AND p.washed_time IS NULL
            JOIN engineering_screen_frame f ON f.frame_id=p.frame_id AND f.v2_registered=1 AND f.del_flag='0'
                 AND f.status='READY'
            JOIN print_frame_stretch s ON s.stretch_id=p.stretch_id AND s.qualified=1 AND s.end_time IS NULL
            WHERE pp.artwork_id=?
            """);
        if (mesh != null) {
            check(mesh > 0, "目数必须大于 0");
            sql.append(" AND s.mesh=?");
            args.add(mesh);
        }
        if (printSide != null && !printSide.isBlank()) {
            sql.append("""
                 AND (EXISTS (SELECT 1 FROM print_style st WHERE st.version_id=p.version_id AND st.print_side=?)
                   OR EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) jt
                              JOIN print_style st2 ON st2.version_id=jt.versionId WHERE st2.print_side=?))
                """);
            args.add(printSide.trim());
            args.add(printSide.trim());
        }
        sql.append(" ORDER BY p.plate_no");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** 供齐套/开工使用的计数口径：同一图案在给定目数与印法下有几张可用网版。 */
    public int countUsable(long artworkId, Integer mesh, String printSide) {
        return usablePlates(artworkId, mesh, printSide).size();
    }

    private int attach(long plateId, List<Long> artworkIds, String operator) {
        int added = 0;
        for (long artworkId : artworkIds) {
            added += jdbc.update("""
                INSERT INTO engineering_screen_plate_pattern(plate_id, artwork_id, create_by, create_time)
                VALUES(?,?,?,NOW(3)) ON DUPLICATE KEY UPDATE artwork_id=artwork_id
                """, plateId, artworkId, operator);
        }
        return added;
    }

    private List<Long> artworkIdsOfVersions(Collection<Long> versionIds) {
        String placeholders = String.join(",", Collections.nCopies(versionIds.size(), "?"));
        return jdbc.queryForList("SELECT DISTINCT artwork_id FROM print_artwork_version WHERE version_id IN ("
                + placeholders + ") ORDER BY artwork_id", Long.class, versionIds.toArray());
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
        String placeholders = String.join(",", Collections.nCopies(artworkIds.size(), "?"));
        List<Long> found = jdbc.queryForList("SELECT artwork_id FROM print_artwork WHERE artwork_id IN ("
                + placeholders + ")", Long.class, artworkIds.toArray());
        check(found.size() == artworkIds.size(), "存在不存在的图案，请重新选择");
    }
}
