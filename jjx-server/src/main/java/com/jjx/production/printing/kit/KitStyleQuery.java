package com.jjx.production.printing.kit;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 齐套样式口径读模型（CONVENTIONS §17，任务码 dev-20261202-001）。
 * 只做单表查询与批量 IN；sources_json 的样式解析在内存完成，跨表组装交给 Service。
 */
@Repository
@RequiredArgsConstructor
public class KitStyleQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    /** 已放行网版（未洗版）：只查单表，来源样式在内存解析。 */
    List<Map<String, Object>> releasedPlates(Collection<Long> versionIds) {
        if (versionIds == null || versionIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT plate_id AS plateId, version_id AS versionId, sources_json AS sourcesJson
            FROM engineering_screen_plate
            WHERE version_id IN (""" + marks(versionIds.size()) + ") AND v2_registered=1"
                + " AND status='RELEASED' AND washed_time IS NULL", versionIds.toArray());
    }

    /** 版本下的样式（样式号 → 所属图案）。 */
    List<Map<String, Object>> stylesOfVersions(Collection<Long> versionIds) {
        if (versionIds == null || versionIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT style_no AS styleNo, version_id AS versionId, artwork_id AS artworkId
            FROM print_style WHERE version_id IN (""" + marks(versionIds.size()) + ") AND style_no<>''",
                versionIds.toArray());
    }

    /** 有可用实体片覆盖的图案集合（旧链路 print_film_copy*，新模型未接管前沿用）。 */
    Set<Long> artworksWithAvailableCopy(Collection<Long> artworkIds) {
        Set<Long> found = new LinkedHashSet<>();
        if (artworkIds == null || artworkIds.isEmpty()) return found;
        List<Long> copyIds = jdbc.queryForList("SELECT copy_id FROM print_film_copy_pattern WHERE artwork_id IN ("
                + marks(artworkIds.size()) + ")", Long.class, artworkIds.toArray());
        if (copyIds.isEmpty()) return found;
        Set<Long> available = new LinkedHashSet<>(jdbc.queryForList(
                "SELECT film_id FROM print_film_copy WHERE film_id IN (" + marks(copyIds.size())
                        + ") AND status IN ('AVAILABLE','REMAINING')", Long.class, copyIds.toArray()));
        if (available.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList("SELECT artwork_id AS artworkId, copy_id AS copyId "
                + "FROM print_film_copy_pattern WHERE artwork_id IN (" + marks(artworkIds.size()) + ")",
                artworkIds.toArray()))
            if (available.contains(((Number) row.get("copyId")).longValue()))
                found.add(((Number) row.get("artworkId")).longValue());
        return found;
    }

    /** 解析网版制版来源里的样式号。 */
    Set<String> styleNosOf(String sourcesJson) {
        Set<String> nos = new LinkedHashSet<>();
        if (sourcesJson == null || sourcesJson.isBlank()) return nos;
        try {
            var root = json.readTree(sourcesJson);
            if (root == null || !root.isArray()) return nos;
            for (var source : root) {
                var styles = source.get("styles");
                if (styles == null || !styles.isArray()) continue;
                for (var style : styles) {
                    String no = style.path("styleNo").asText("");
                    if (!no.isBlank()) nos.add(no);
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
            // 来源格式异常按“无样式”处理，不把异常当齐全
        }
        return nos;
    }
}
