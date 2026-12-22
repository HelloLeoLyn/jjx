package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 色版详情读模型（dev-20261222-018）：不写业务数据。
 * style/film_style_current/film_version 聚合内三表按主键读取本行内容与生效版本；
 * 产品身份通过共版查询按 product 主键批量 IN 补齐。最新规范版本按 film_master 产品唯一键、
 * film_version.active_master_id 唯一键读取，不用最新规范版本覆盖本行生效版本。
 */
@Repository
@RequiredArgsConstructor
public class FilmStyleDetailQuery {
    private final JdbcTemplate jdbc;
    private final FilmStyleCoPlateQuery groups;
    private final FilmLedgerQuery ledger;

    public record Detail(Map<String, Object> style, List<Map<String, Object>> members, Integer latestVersionNo) {}

    @Transactional(readOnly = true)
    public Detail detail(long styleId) {
        if (styleId <= 0) throw new BusinessException(422, "色版ID无效");
        var rows = jdbc.queryForList("""
                SELECT s.style_id AS styleId,s.style_no AS styleNo,s.name,s.product_id AS productId,
                       s.co_plate_group_id AS coPlateGroupId,s.color_no AS colorNo,s.print_side AS printSide,
                       s.print_options AS printOptions,s.finish,s.mesh,s.status,s.image_file_id AS imageFileId,
                       c.version_id AS effectiveVersionId,v.version_no AS effectiveVersionNo
                  FROM style s
                  LEFT JOIN film_style_current c ON c.style_id=s.style_id
                  LEFT JOIN film_version v ON v.version_id=c.version_id
                 WHERE s.style_id=?
                """, styleId);
        if (rows.isEmpty()) throw new BusinessException(404, "色版不存在，请刷新列表");
        var style = rows.getFirst();
        var identities = groups.identities(groups.expand(List.of(styleId)));
        var identity = identities.get(styleId);
        if (identity != null) {
            style.put("productCode", identity.get("productCode"));
            style.put("productName", identity.get("productName"));
        }
        style.put("availableCopyCount", ledger.availableCopyCounts(List.of(styleId)).getOrDefault(styleId, 0));
        style.put("availablePlateCount", ledger.availablePlateCounts(List.of(styleId)).getOrDefault(styleId, 0));
        Integer latest = null;
        if (style.get("productId") instanceof Number productId) {
            var versions = jdbc.queryForList("""
                    SELECT v.version_no FROM film_master m
                      JOIN film_version v ON v.active_master_id=m.master_id
                     WHERE m.product_id=?
                    """, Integer.class, productId.longValue());
            if (!versions.isEmpty()) latest = versions.getFirst();
        }
        var members = identities.entrySet().stream().filter(entry -> entry.getKey() != styleId)
                .map(Map.Entry::getValue).toList();
        return new Detail(style, members, latest);
    }
}
