package com.jjx.engineering.printing.screen;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 网版-图案与开工找版读模型（CONVENTIONS §17，任务码 dev-20261201-011）。
 * 只做单表查询与批量 IN；可用性判定（框、绷网、印法）在调用方内存组装，字段名与改造前一致。
 */
@Repository
@RequiredArgsConstructor
public class ScreenPlatePatternQuery {
    private final JdbcTemplate jdbc;

    static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    List<Long> artworkIdsOfPlate(long plateId) {
        return jdbc.queryForList("SELECT artwork_id FROM engineering_screen_plate_pattern WHERE plate_id=? ORDER BY artwork_id",
                Long.class, plateId);
    }

    /** 图案主档（含层）：批量 IN，供调用方拼 artworkNo/artworkName/family。 */
    Map<Long, Map<String, Object>> artworks(Collection<Long> artworkIds) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        Map<Long, Map<String, Object>> found = new HashMap<>();
        if (artworkIds == null || artworkIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT artwork_id AS artworkId, artwork_no AS artworkNo, name AS artworkName, family "
                        + "FROM print_artwork WHERE artwork_id IN (" + marks(artworkIds.size()) + ")",
                artworkIds.toArray()))
            found.put(((Number) row.get("artworkId")).longValue(), row);
        return found;
    }

    List<Long> plateIdsOfArtwork(long artworkId) {
        return jdbc.queryForList("SELECT plate_id FROM engineering_screen_plate_pattern WHERE artwork_id=?",
                Long.class, artworkId);
    }

    /** 已放行、未洗版的新模型网版：单表，按版号排序。 */
    List<Map<String, Object>> releasedPlates(Collection<Long> plateIds) {
        if (plateIds == null || plateIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT plate_id AS plateId, plate_no AS plateNo, position, version_id AS versionId,
                   frame_id AS frameId, stretch_id AS stretchId, sources_json AS sourcesJson
            FROM engineering_screen_plate
            WHERE plate_id IN (""" + marks(plateIds.size()) + ") AND v2_registered=1"
                + " AND status='RELEASED' AND washed_time IS NULL ORDER BY plate_no",
                plateIds.toArray());
    }

    /** 可用网框号：批量 IN，状态过滤在单表内完成。 */
    Map<Long, String> frameNos(Collection<Long> frameIds) {
        Map<Long, String> found = new HashMap<>();
        if (frameIds == null || frameIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList("""
                SELECT frame_id AS frameId, frame_no AS frameNo FROM engineering_screen_frame
                WHERE frame_id IN (""" + marks(frameIds.size()) + ") AND v2_registered=1"
                + " AND del_flag='0' AND status='READY'",
                frameIds.toArray()))
            found.put(((Number) row.get("frameId")).longValue(), Objects.toString(row.get("frameNo"), null));
        return found;
    }

    /** 当前开放段绷网（合格、未结束）：批量 IN，可带目数过滤。 */
    Map<Long, Map<String, Object>> openStretches(Collection<Long> stretchIds, Integer mesh) {
        Map<Long, Map<String, Object>> found = new HashMap<>();
        if (stretchIds == null || stretchIds.isEmpty()) return found;
        List<Object> args = new ArrayList<>(stretchIds);
        StringBuilder sql = new StringBuilder("""
            SELECT stretch_id AS stretchId, mesh, tension_n_cm AS tensionNcm
            FROM print_frame_stretch
            WHERE stretch_id IN (""" + marks(stretchIds.size()) + ") AND qualified=1 AND end_time IS NULL");
        if (mesh != null) {
            sql.append(" AND mesh=?");
            args.add(mesh);
        }
        for (Map<String, Object> row : jdbc.queryForList(sql.toString(), args.toArray()))
            found.put(((Number) row.get("stretchId")).longValue(), row);
        return found;
    }

    /** 指定印法对应的版本集合：单表 IN，供调用方判断网版版本是否命中。 */
    Set<Long> versionIdsWithPrintSide(Collection<Long> versionIds, String printSide) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        Set<Long> found = new HashSet<>();
        if (versionIds == null || versionIds.isEmpty()) return found;
        List<Object> args = new ArrayList<>(versionIds);
        args.add(printSide);
        found.addAll(jdbc.queryForList("SELECT DISTINCT version_id FROM print_style WHERE version_id IN ("
                + marks(versionIds.size()) + ") AND print_side=?", Long.class, args.toArray()));
        return found;
    }

    /** 版本所属图案：单表 IN。 */
    List<Long> artworkIdsOfVersions(Collection<Long> versionIds) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if (versionIds == null || versionIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT DISTINCT artwork_id FROM print_artwork_version WHERE version_id IN ("
                + marks(versionIds.size()) + ") ORDER BY artwork_id", Long.class, versionIds.toArray());
    }

    List<Long> existingArtworkIds(Collection<Long> artworkIds) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if (artworkIds == null || artworkIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT artwork_id FROM print_artwork WHERE artwork_id IN ("
                + marks(artworkIds.size()) + ")", Long.class, artworkIds.toArray());
    }
}
