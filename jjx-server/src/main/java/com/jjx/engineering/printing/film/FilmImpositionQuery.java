package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 菲林拼版读模型（CONVENTIONS §17）：拼版列表/详情/行明细。
 * 主表 film_imposition 单表分页；行明细 3 表 JOIN（line→style→product，均在主键/唯一键关联），
 * 只为展示产品色版与版本，不做任何写入；跨聚合字段一律按 ID 批量 IN，不拼业务写模型。
 */
@Repository
@RequiredArgsConstructor
public class FilmImpositionQuery {
    private final JdbcTemplate jdbc;

    /** 拼版分页：productId 只用于追溯/出片候选筛选，经 line→style 索引 EXISTS 过滤。 */
    Map<String, Object> page(String keyword, String status, Long productId, int size, int offset) {
        var where = new StringBuilder(" WHERE 1=1");
        var args = new ArrayList<Object>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (i.imposition_no LIKE ? OR i.name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND i.status=?");
            args.add(status);
        }
        if (productId != null) {
            where.append(" AND EXISTS (SELECT 1 FROM film_imposition_line l JOIN style s ON s.style_id=l.style_id"
                    + " WHERE l.imposition_id=i.imposition_id AND s.product_id=?)");
            args.add(productId);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM film_imposition i" + where, Long.class,
                args.toArray());
        var pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add(offset);
        var rows = jdbc.queryForList("""
            SELECT i.imposition_id AS impositionId,i.imposition_no AS impositionNo,i.name,i.status,
                   i.lock_version AS revision,i.remark,i.design_file_id AS designFileId,
                   i.design_fingerprint AS designFingerprint,i.create_by AS createBy,
                   i.create_time AS createTime
              FROM film_imposition i
            """ + where + " ORDER BY i.imposition_id DESC LIMIT ? OFFSET ?", pageArgs.toArray());
        enrich(rows);
        var result = new LinkedHashMap<String, Object>();
        result.put("records", rows);
        result.put("total", total == null ? 0L : total);
        return result;
    }

    /** 拼版头（单表主键）。 */
    Map<String, Object> header(long id) {
        var rows = jdbc.queryForList("""
            SELECT imposition_id AS impositionId,imposition_no AS impositionNo,name,status,
                   lock_version AS revision,remark,design_file_id AS designFileId,
                   design_fingerprint AS designFingerprint,create_by AS createBy,
                   create_time AS createTime,update_by AS updateBy,update_time AS updateTime
              FROM film_imposition WHERE imposition_id=?
            """, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 拼版详情：头 + 行明细；行按 sort_no、line_id 升序。 */
    Map<String, Object> detail(long id) {
        var header = header(id);
        if (header == null) return null;
        var lines = lines(id);
        enrich(List.of(header));
        var products = new LinkedHashMap<Long, Map<String, Object>>();
        for (var line : lines) {
            Object productId = line.get("productId");
            if (productId instanceof Number number)
                products.putIfAbsent(number.longValue(), Map.of(
                        "productId", number.longValue(),
                        "productCode", Objects.toString(line.get("productCode"), ""),
                        "productName", Objects.toString(line.get("productName"), "")));
        }
        var result = new LinkedHashMap<>(header);
        result.put("lines", lines);
        result.put("products", new ArrayList<>(products.values()));
        return result;
    }

    /**
     * 行明细（读模型展示）：line→style→product 三表 JOIN，关联列均为主键；
     * 只在 imposition_id 索引限定的有限集合上关联，按 sort_no 返回。
     */
    List<Map<String, Object>> lines(long impositionId) {
        return jdbc.queryForList("""
            SELECT l.line_id AS lineId,l.imposition_id AS impositionId,l.style_id AS styleId,
                   l.film_version_id AS filmVersionId,l.version_no AS versionNo,l.x,l.y,l.rotation,
                   l.sort_no AS sortNo,s.style_no AS styleNo,s.name,s.color_no AS colorNo,
                   s.print_side AS printSide,s.finish,s.mesh,s.status AS styleStatus,
                   s.product_id AS productId,p.product_code AS productCode,p.product_name AS productName
              FROM film_imposition_line l
              JOIN style s ON s.style_id=l.style_id
              LEFT JOIN product p ON p.product_id=s.product_id
             WHERE l.imposition_id=? ORDER BY l.sort_no,l.line_id
            """, impositionId);
    }

    /**
     * 版式指纹用行（dev-20261209-001）：只读 film_imposition_line 单表，按拼版ID批量 IN；
     * 列表页一次取当页全部行，避免逐拼版查询。字段与 fingerprint 口径一一对应。
     */
    List<Map<String, Object>> layoutLines(java.util.Collection<Long> impositionIds) {
        if (impositionIds == null || impositionIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT imposition_id AS impositionId,line_id AS lineId,style_id AS styleId,
                   film_version_id AS filmVersionId,x,y,rotation,sort_no AS sortNo
              FROM film_imposition_line
             WHERE imposition_id IN (""" + FilmQuery.marks(impositionIds.size())
                + ") ORDER BY imposition_id,sort_no,line_id", impositionIds.toArray());
    }

    /** 可用底片快照：重复出片判定按「行身份 + 版本」签名比对，历史片快照不被当前拼版行改写。 */
    List<Map<String, Object>> usableCopies(long impositionId) {
        return jdbc.queryForList("""
            SELECT copy_id AS copyId,copy_no AS copyNo,content_snapshot AS contentSnapshot
              FROM film_copy WHERE imposition_id=? AND status IN ('AVAILABLE','REMAINING')
             ORDER BY copy_id
            """, impositionId);
    }

    /** 列表补充行数/产品数/产品标签：3 表聚合，只在当页 imposition_id 集合上计算。 */
    private void enrich(List<Map<String, Object>> rows) {
        var ids = rows.stream().map(row -> ((Number) row.get("impositionId")).longValue()).distinct().toList();
        if (ids.isEmpty()) return;
        var stats = new HashMap<Long, Map<String, Object>>();
        for (var row : jdbc.queryForList("""
                SELECT l.imposition_id AS impositionId,COUNT(*) AS lineCount,
                       COUNT(DISTINCT s.product_id) AS productCount,
                       GROUP_CONCAT(DISTINCT CONCAT(p.product_code,' ',p.product_name)
                                    ORDER BY p.product_id SEPARATOR ' / ') AS productLabels
                  FROM film_imposition_line l
                  JOIN style s ON s.style_id=l.style_id
                  LEFT JOIN product p ON p.product_id=s.product_id
                 WHERE l.imposition_id IN (""" + FilmQuery.marks(ids.size()) + ") GROUP BY l.imposition_id",
                ids.toArray()))
            stats.put(((Number) row.get("impositionId")).longValue(), row);
        for (var row : rows) {
            var stat = stats.get(((Number) row.get("impositionId")).longValue());
            row.put("lineCount", stat == null ? 0 : ((Number) stat.get("lineCount")).intValue());
            row.put("productCount", stat == null ? 0 : ((Number) stat.get("productCount")).intValue());
            row.put("productLabels", stat == null ? "" : Objects.toString(stat.get("productLabels"), ""));
        }
    }
}
