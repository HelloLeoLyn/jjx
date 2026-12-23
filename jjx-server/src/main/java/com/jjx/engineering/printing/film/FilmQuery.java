package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 印刷三对象模型读模型（CONVENTIONS §17，任务码 dev-20261202-003）。
 * 只做单表查询与批量 IN，跨表组装在 Service 内存完成；组合层级用 film 单表的递归 CTE。
 */
@Repository
@RequiredArgsConstructor
public class FilmQuery {
    private final JdbcTemplate jdbc;

    static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    List<Map<String, Object>> films(String keyword, String status, int pageSize, int offset) {
        StringBuilder sql = new StringBuilder("""
            SELECT film_id AS filmId, film_no AS filmNo, name, design_file_id AS designFileId,
                   parent_film_id AS parentFilmId, status, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime
            FROM film WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (film_no LIKE ? OR name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status=?");
            args.add(status);
        }
        sql.append(" ORDER BY film_id DESC LIMIT ? OFFSET ?");
        args.add(pageSize);
        args.add(offset);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    long filmCount(String keyword, String status) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM film WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (film_no LIKE ? OR name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status=?");
            args.add(status);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    Map<String, Object> film(long filmId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT film_id AS filmId, film_no AS filmNo, name, design_file_id AS designFileId,
                   design_source_json AS designSourceJson, parent_film_id AS parentFilmId,
                   status, lock_version AS revision, create_by AS createBy, create_time AS createTime,
                   update_by AS updateBy, update_time AS updateTime
            FROM film WHERE film_id=?
            """, filmId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Map<String, Object>> styles(String keyword, int pageSize, int offset) {
        StringBuilder sql = new StringBuilder("""
            SELECT style_id AS styleId, style_no AS styleNo, name, image_file_id AS imageFileId,
                   product_id AS productId, color_no AS colorNo, ink_no AS inkNo,
                   ink_material_id AS inkMaterialId,
                   print_side AS printSide, print_options AS printOptions, finish, mesh, status, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime
            FROM style WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (style_no LIKE ? OR name LIKE ? OR color_no LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY style_id DESC LIMIT ? OFFSET ?");
        args.add(pageSize);
        args.add(offset);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    long styleCount(String keyword) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM style WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (style_no LIKE ? OR name LIKE ? OR color_no LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    Map<Long, Integer> filmRefCounts(Collection<Long> styleIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT style_id AS styleId, COUNT(*) AS c FROM film_style_rel WHERE style_id IN ("
                        + marks(styleIds.size()) + ") GROUP BY style_id", styleIds.toArray()))
            found.put(((Number) row.get("styleId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    Map<String, Object> style(long styleId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT style_id AS styleId, style_no AS styleNo, name, image_file_id AS imageFileId,
                   product_id AS productId, color_no AS colorNo, ink_no AS inkNo,
                   ink_material_id AS inkMaterialId,
                   print_side AS printSide, print_options AS printOptions, finish, mesh, status, lock_version AS revision
            FROM style WHERE style_id=?
            """, styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 样式启用读模型：各归属单表读取，逐项给出缺失内容。 */
    List<String> styleActivationIssues(long styleId) {
        var issues = new ArrayList<String>();
        var style = style(styleId);
        if (style == null) return List.of("样式不存在");
        if (Objects.toString(style.get("name"), "").isBlank()) issues.add("样式名称未填写");
        if (Objects.toString(style.get("colorNo"), "").isBlank()) issues.add("色号未填写");
        Object productId = style.get("productId");
        if (!(productId instanceof Number product)) issues.add("未关联产品");
        else {
            var products = jdbc.queryForList("SELECT machine_model,product_status FROM product WHERE product_id=?", product.longValue());
            if (products.isEmpty()) issues.add("关联产品不存在");
            else {
                var row = products.getFirst();
                if (Objects.toString(row.get("machine_model"), "").isBlank()) issues.add("产品机种未填写");
                int status = ((Number) row.get("product_status")).intValue();
                if (status == com.jjx.product.enums.ProductEnums.Status.OBSOLETE.getValue()
                        || status == com.jjx.product.enums.ProductEnums.Status.CANCELLED.getValue())
                    issues.add("关联产品已停产或取消");
            }
        }
        Object imageId = style.get("imageFileId");
        if (!(imageId instanceof Number image)) issues.add("样式图片未上传");
        else {
            var files = jdbc.queryForList("SELECT biz_type,biz_id,file_type,deleted,upload_state FROM sys_attachment WHERE id=?", image.longValue());
            if (files.isEmpty() || attachmentDeleted(files.getFirst().get("deleted"))
                    || !Objects.toString(files.getFirst().get("file_type"), "").startsWith("image/")
                    || !"BOUND".equals(Objects.toString(files.getFirst().get("upload_state"), ""))
                    || !"film-style".equals(Objects.toString(files.getFirst().get("biz_type"), ""))
                    || !(files.getFirst().get("biz_id") instanceof Number owner && owner.longValue() == styleId))
                issues.add("样式图片无效，请重新上传");
        }
        var filmIds = filmIdsOfStyle(styleId);
        if (!filmIds.isEmpty()) {
            var statuses = jdbc.queryForList("SELECT status FROM film WHERE film_id IN (" + marks(filmIds.size()) + ")", filmIds.toArray());
            if (statuses.stream().noneMatch(row -> "ACTIVE".equals(row.get("status"))))
                issues.add("关联菲林档案均不可用");
        }
        return issues;
    }

    /** MySQL tinyint(1) 的 JDBC 回值可能是 Boolean，也可能是 Number。未知值按无效附件处理。 */
    private static boolean attachmentDeleted(Object value) {
        if (value instanceof Boolean deleted) return deleted;
        if (value instanceof Number deleted) return deleted.intValue() != 0;
        return true;
    }

    List<Map<String, Object>> productsByIds(Collection<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT product_id AS productId, product_code AS productCode, product_name AS productName "
                + "FROM product WHERE product_id IN (" + marks(productIds.size()) + ")", productIds.toArray());
    }

    /** 样式编辑回显读模型：film_id 主键批量 IN；不跨聚合 JOIN。 */
    List<Map<String, Object>> filmsByIds(Collection<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT film_id AS filmId, film_no AS filmNo, name FROM film WHERE film_id IN ("
                + marks(filmIds.size()) + ") ORDER BY film_id", filmIds.toArray());
    }

    List<Long> filmIdsOfStyle(long styleId) {
        return jdbc.queryForList("SELECT film_id FROM film_style_rel WHERE style_id=? ORDER BY film_id",
                Long.class, styleId);
    }

    long copyCoverageOfStyle(long styleId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=?", Long.class, styleId);
        return count == null ? 0L : count;
    }

    /** 该样式是否已被指定菲林的实体片覆盖（移除样式关联前的保护）。 */
    long copyCoverageOfStyleInFilm(long styleId, long filmId) {
        Long count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM film_copy_style cs
            JOIN film_copy c ON c.copy_id=cs.copy_id
            WHERE cs.style_id=? AND c.film_id=?
            """, Long.class, styleId, filmId);
        return count == null ? 0L : count;
    }

    /** 批量取样式状态（新增关联只允许 ACTIVE；已有关联的停用样式可保留）。 */
    Map<Long, String> styleStatuses(Collection<Long> styleIds) {
        Map<Long, String> found = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT style_id AS styleId, status FROM style WHERE style_id IN ("
                        + marks(styleIds.size()) + ")", styleIds.toArray()))
            found.put(((Number) row.get("styleId")).longValue(), Objects.toString(row.get("status"), ""));
        return found;
    }

    /**
     * 网版是否引用该样式（sources_json 的 styles[].styleId 或旧快照 styleNo，任何版状态都算）。
     * 历史快照不改色版号，优先按稳定的 styleId 关联。
     */
    long plateRefCountOfStyle(long styleId, String styleNo) {
        if (styleId <= 0 && (styleNo == null || styleNo.isBlank())) return 0L;
        Long count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM engineering_screen_plate p
            CROSS JOIN JSON_TABLE(p.sources_json, '$[*].styles[*]'
                COLUMNS (style_id BIGINT PATH '$.styleId', style_no VARCHAR(64) PATH '$.styleNo')) jt
            WHERE p.sources_json IS NOT NULL
              AND ((? > 0 AND jt.style_id = ?) OR jt.style_no = ?)
            """, Long.class, styleId, styleId, styleNo == null ? "" : styleNo);
        return count == null ? 0L : count;
    }

    Map<Long, Integer> copyRefCounts(Collection<Long> styleIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT style_id AS styleId, COUNT(*) AS c FROM film_copy_style WHERE style_id IN ("
                        + marks(styleIds.size()) + ") GROUP BY style_id", styleIds.toArray()))
            found.put(((Number) row.get("styleId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    Map<Long, Integer> plateRefCountsByIds(Collection<Long> styleIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList("""
                SELECT jt.style_id AS styleId, COUNT(*) AS c
                FROM engineering_screen_plate p
                CROSS JOIN JSON_TABLE(p.sources_json, '$[*].styles[*]'
                    COLUMNS (style_id BIGINT PATH '$.styleId')) jt
                WHERE p.sources_json IS NOT NULL AND jt.style_id IN (""" + marks(styleIds.size()) + """
                )
                GROUP BY jt.style_id
                """, styleIds.toArray()))
            found.put(((Number) row.get("styleId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    /** 停用影响：引用该样式的档案及每个档案的样式数。 */
    List<Map<String, Object>> filmsOfStyle(long styleId) {
        var ids=filmIdsOfStyle(styleId);if(ids.isEmpty())return List.of();
        var counts=new HashMap<Long,Integer>();
        for(var row:jdbc.queryForList("SELECT film_id AS filmId,COUNT(*) AS c FROM film_style_rel WHERE film_id IN ("+marks(ids.size())+") GROUP BY film_id",ids.toArray()))counts.put(((Number)row.get("filmId")).longValue(),((Number)row.get("c")).intValue());
        var rows=jdbc.queryForList("SELECT film_id AS filmId,film_no AS filmNo,name,status FROM film WHERE film_id IN ("+marks(ids.size())+") ORDER BY film_no",ids.toArray());
        for(var row:rows)row.put("styleCount",counts.getOrDefault(((Number)row.get("filmId")).longValue(),0));
        return rows;
    }

    List<Map<String, Object>> copiesOfStyle(long styleId) {
        return jdbc.queryForList("""
            SELECT c.copy_id AS copyId, c.copy_no AS copyNo, c.film_id AS filmId, f.film_no AS filmNo,
                   c.status, c.location
            FROM film_copy_style cs JOIN film_copy c ON c.copy_id=cs.copy_id
            LEFT JOIN film f ON f.film_id=c.film_id
            WHERE cs.style_id=? ORDER BY c.copy_no
            """, styleId);
    }

    List<Map<String, Object>> platesOfStyleNo(String styleNo) {
        if (styleNo == null || styleNo.isBlank()) return List.of();
        return jdbc.queryForList("""
            SELECT plate_id AS plateId, plate_no AS plateNo, film_id AS filmId, status
            FROM engineering_screen_plate
            WHERE sources_json IS NOT NULL AND JSON_SEARCH(sources_json,'one',?,NULL,'$[*].styles[*].styleNo') IS NOT NULL
            ORDER BY plate_no
            """, styleNo);
    }

    List<Map<String, Object>> specItemsReferencing(String styleNo, long styleId) {
        String no = styleNo == null ? "" : styleNo;
        return jdbc.queryForList("""
            SELECT i.spec_version_id AS versionId, v.version_no AS versionNo, v.status, v.product_id AS productId,
                   i.snapshot_json AS snapshotJson
            FROM product_work_spec_item i JOIN product_work_spec_version v ON v.id=i.spec_version_id
            WHERE i.resource_type IN ('SPEC_JSON','DOCSET_JSON')
              AND (i.snapshot_json LIKE ? OR i.snapshot_json LIKE ?)
            ORDER BY v.id DESC, i.resource_type
            """, "%" + no + "%", "%" + styleId + "%");
    }

    /** 读模型：网版按样式标识粗筛，提供者再解析核对，兼容 styleId/styleNo。 */
    List<Map<String,Object>> plateImpacts(String no,long id){
        return jdbc.queryForList("SELECT plate_id AS plateId,plate_no AS plateNo,film_id AS filmId,status,sources_json AS sourcesJson FROM engineering_screen_plate WHERE sources_json IS NOT NULL AND (sources_json LIKE ? OR sources_json LIKE ?) ORDER BY plate_id","%"+no+"%","%"+id+"%");
    }

    /** 候选读模型：关联表先取ID，style单表过滤并分页，无跨聚合JOIN。 */
    Map<String,Object> rebindCandidates(long sourceId,Long productId,List<Long> associated,boolean mustBeLinked,String keyword,int page,int size){
        StringBuilder where=new StringBuilder(" WHERE status='ACTIVE' AND style_id<>?");var args=new ArrayList<Object>();args.add(sourceId);
        if(productId!=null){where.append(" AND product_id=?");args.add(productId);}
        if(mustBeLinked&&associated.isEmpty())return Map.of("records",List.of(),"total",0,"pageNum",page,"pageSize",size);
        if(!associated.isEmpty()){where.append(" AND style_id ").append(mustBeLinked?"IN (":"NOT IN (").append(marks(associated.size())).append(")");args.addAll(associated);}
        if(keyword!=null&&!keyword.isBlank()){where.append(" AND (style_no LIKE ? OR name LIKE ? OR color_no LIKE ?)");String like="%"+keyword.trim()+"%";args.add(like);args.add(like);args.add(like);}
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM style"+where,Long.class,args.toArray());
        args.add(size);args.add((long)(page-1)*size);
        var records=jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo,name,product_id AS productId,status FROM style"+where+" ORDER BY style_id DESC LIMIT ? OFFSET ?",args.toArray());
        return Map.of("records",records,"total",total==null?0:total,"pageNum",page,"pageSize",size);
    }

    List<Map<String, Object>> routingItemsReferencing(String styleNo, long styleId) {
        String no = styleNo == null ? "" : styleNo;
        return jdbc.queryForList("""
            SELECT i.detail_id AS itemId, i.routing_id AS routingId, i.process_name AS processName,
                   i.film_id AS filmId, i.film_style_json AS filmStyleJson, i.print_requirements AS printRequirements,
                   r.routing_code AS routingCode, r.routing_version AS routingVersion,
                   r.is_current AS isCurrent, r.approve_status AS approveStatus
            FROM engineering_routing_item i JOIN engineering_routing r ON r.routing_id=i.routing_id
            WHERE i.film_style_json IS NOT NULL AND (i.film_style_json LIKE ? OR i.film_style_json LIKE ?)
            ORDER BY i.detail_id
            """, "%" + no + "%", "%" + styleId + "%");
    }

    Map<String, Object> routingItem(long itemId) {
        var rows = jdbc.queryForList("""
            SELECT i.detail_id AS itemId, i.routing_id AS routingId, i.process_name AS processName,
                   i.film_id AS filmId, i.film_style_json AS filmStyleJson, i.print_requirements AS printRequirements,
                   r.routing_code AS routingCode, r.routing_version AS routingVersion,
                   r.is_current AS isCurrent, r.approve_status AS approveStatus
            FROM engineering_routing_item i JOIN engineering_routing r ON r.routing_id=i.routing_id
            WHERE i.detail_id=?
            """, itemId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    boolean styleLinked(long filmId, long styleId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM film_style_rel WHERE film_id=? AND style_id=?",
                Long.class, filmId, styleId);
        return count != null && count > 0;
    }

    Map<String, Object> disableImpactRequest(String requestId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT request_hash AS requestHash, result_snapshot AS resultSnapshot
            FROM engineering_resource_maintenance WHERE request_id=? LIMIT 1
            """, requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 档案存在未取消的出片申请（换设计图锁定判据）。 */
    long activeRequestCount(String bizType, long bizId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM biz_request WHERE biz_type=? AND biz_id=? AND status<>'CANCELLED'",
                Long.class, bizType, bizId);
        return count == null ? 0L : count;
    }

    /** 出片读模型：先读取原始关联，不能用 JOIN 将失效样式关联过滤掉。主键(film_id,style_id)。 */
    record FilmStyleLink(long filmId, long styleId) {}

    List<Map<String, Object>> issueMembers(Collection<Long> filmIds) {
        if (filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT film_id AS filmId,film_no AS filmNo,name,parent_film_id AS parentId"
                + " FROM film WHERE film_id IN (" + marks(filmIds.size()) + ") ORDER BY film_id", filmIds.toArray());
    }

    List<FilmStyleLink> issueStyleLinks(Collection<Long> filmIds) {
        if (filmIds.isEmpty()) return List.of();
        return jdbc.query("SELECT film_id,style_id FROM film_style_rel WHERE film_id IN ("
                        + marks(filmIds.size()) + ") ORDER BY film_id,style_id",
                (rs, n) -> new FilmStyleLink(rs.getLong("film_id"), rs.getLong("style_id")),
                filmIds.toArray());
    }

    /** 样式聚合单表批量 IN；出片快照不需要跨聚合产品展示字段。按style主键读取。 */
    List<Map<String, Object>> issueStyles(Collection<Long> styleIds) {
        if (styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
                SELECT style_id AS styleId,style_no AS styleNo,name,color_no AS colorNo,
                       ink_no AS inkNo,ink_material_id AS inkMaterialId,print_side AS printSide, print_options AS printOptions,
                       finish,mesh,status FROM style WHERE style_id IN (
                """ + marks(styleIds.size()) + ") ORDER BY style_no,style_id", styleIds.toArray());
    }

    List<Map<String, Object>> stylesOfFilms(Collection<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT r.film_id AS filmId, s.style_id AS styleId, s.style_no AS styleNo, s.name,
                   s.color_no AS colorNo, s.ink_no AS inkNo, s.ink_material_id AS inkMaterialId, s.print_side AS printSide, s.print_options AS printOptions,
                   s.finish, s.mesh, s.status, s.product_id AS productId,
                   p.product_code AS productCode, p.product_name AS productName
            FROM film_style_rel r JOIN style s ON s.style_id=r.style_id
            LEFT JOIN product p ON p.product_id=s.product_id
            WHERE r.film_id IN (""" + marks(filmIds.size()) + ") ORDER BY s.style_no", filmIds.toArray());
    }

    /** 组合层级（含自身），单表递归 CTE。 */
    List<Long> selfAndDescendants(long filmId) {
        return jdbc.queryForList("""
            WITH RECURSIVE tree AS (
                SELECT film_id FROM film WHERE film_id=?
                UNION ALL
                SELECT f.film_id FROM film f JOIN tree t ON f.parent_film_id=t.film_id
            ) SELECT film_id FROM tree
            """, Long.class, filmId);
    }

    List<Long> childFilmIds(long filmId) {
        return jdbc.queryForList("SELECT film_id FROM film WHERE parent_film_id=?", Long.class, filmId);
    }

    /**
     * 底片列表读模型：film_copy 筛选后分页；档案/拼版名按本页ID分表IN补齐。
     * 拼版片 film_id 为空（迁移466），不按档案关联过滤，避免漏片。
     */
    List<Map<String, Object>> copies(String keyword, String status, Long filmId, int pageSize, int offset) {
        return copies(keyword, status, filmId, null, pageSize, offset);
    }

    List<Map<String, Object>> copies(String keyword, String status, Long filmId, Long impositionId,
                                     int pageSize, int offset) {
        return copies(copyListFilter(keyword, status, filmId, impositionId, null), pageSize, offset);
    }

    /** 筛选先于分页；主表单表读，跨聚合只用事先取得的ID集合，不做跨聚合JOIN。 */
    record CopyListFilter(String where, List<Object> args) {}

    CopyListFilter copyListFilter(String keyword, String status, Long filmId, Long impositionId, Long productId) {
        return copyListFilter(keyword, status, filmId, impositionId, productId, false);
    }

    CopyListFilter copyListFilter(String keyword, String status, Long filmId, Long impositionId, Long productId, boolean usableOnly) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (usableOnly) where.append(" AND c.status IN ('AVAILABLE','REMAINING')");
        if (status != null && !status.isBlank()) { where.append(" AND c.status=?"); args.add(status); }
        if (filmId != null) { where.append(" AND c.film_id=?"); args.add(filmId); }
        if (impositionId != null) { where.append(" AND c.imposition_id=?"); args.add(impositionId); }
        if (productId != null) {
            var styles = jdbc.queryForList("SELECT style_id FROM style WHERE product_id=?", Long.class, productId);
            where.append(" AND ");
            appendCoveredStyles(where, args, styles);
        }
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            var films = jdbc.queryForList("SELECT film_id FROM film WHERE film_no LIKE ? OR name LIKE ?", Long.class, like, like);
            var impositions = jdbc.queryForList("SELECT imposition_id FROM film_imposition WHERE imposition_no LIKE ? OR name LIKE ?", Long.class, like, like);
            var requests = jdbc.queryForList("SELECT request_id FROM biz_request WHERE request_no LIKE ?", Long.class, like);
            var styles = jdbc.queryForList("SELECT style_id FROM style WHERE style_no LIKE ?", Long.class, like);
            where.append(" AND (c.copy_no LIKE ?"); args.add(like);
            appendAlternativeIds(where, args, "c.film_id", films);
            appendAlternativeIds(where, args, "c.imposition_id", impositions);
            appendAlternativeIds(where, args, "c.request_id", requests);
            if (!styles.isEmpty()) { where.append(" OR "); appendCoveredStyles(where, args, styles); }
            where.append(")");
        }
        return new CopyListFilter(where.toString(), args);
    }

    private void appendCoveredStyles(StringBuilder where, List<Object> args, List<Long> styles) {
        if (styles.isEmpty()) { where.append("1=0"); return; }
        // film_copy_style 的 style_id 索引先过滤；共享底片只返回一个copy_id，不因覆盖多行重复。
        where.append("c.copy_id IN (SELECT copy_id FROM film_copy_style WHERE style_id IN (")
                .append(marks(styles.size())).append("))");
        args.addAll(styles);
    }
    private void appendAlternativeIds(StringBuilder where, List<Object> args, String column, List<Long> ids) {
        if (ids.isEmpty()) return;
        where.append(" OR ").append(column).append(" IN (").append(marks(ids.size())).append(")");
        args.addAll(ids);
    }

    List<Map<String, Object>> copies(CopyListFilter filter, int pageSize, int offset) {
        var args = new ArrayList<>(filter.args());
        args.add(pageSize); args.add(offset);
        var rows = jdbc.queryForList("""
            SELECT c.copy_id AS copyId, c.copy_no AS copyNo, c.status, c.location,
                   c.location_id AS locationId, c.slot_no AS slotNo,
                   c.parent_copy_id AS parentCopyId, c.lock_version AS revision,c.request_id AS requestId,
                   c.create_time AS createTime,c.create_by AS createBy,
                   c.received_time AS receivedTime, c.size AS size,
                   c.film_version_id AS filmVersionId,
                   JSON_UNQUOTE(JSON_EXTRACT(c.content_snapshot,'$.versionNo')) AS filmVersionNo,
                   c.design_source_json AS designSourceJson,
                   c.film_id AS filmId, c.imposition_id AS impositionId,
                   CASE WHEN c.imposition_id IS NOT NULL THEN 'IMPOSITION' ELSE 'FILM' END AS sourceType
              FROM film_copy c
            """ + filter.where() + " ORDER BY c.copy_id DESC LIMIT ? OFFSET ?", args.toArray());
        attachCopySources(rows);
        attachLocationLabels(rows);
        var requestIds=rows.stream().map(row->row.get("requestId")).filter(Objects::nonNull).distinct().toList();
        var labels=new HashMap<Long,Object>();
        if(!requestIds.isEmpty())for(var row:jdbc.queryForList("SELECT request_id AS requestId,request_no AS requestNo FROM biz_request WHERE request_id IN ("+marks(requestIds.size())+")",requestIds.toArray()))labels.put(((Number)row.get("requestId")).longValue(),row.get("requestNo"));
        for(var row:rows)row.put("requestNo",row.get("requestId") instanceof Number n?labels.get(n.longValue()):null);
        // 追溯三段（dev-20261209-013）：申请=create_time/create_by，出片与回片取维护履历的
        // 操作人与时间（单表按 copy_id 批量 IN，读模型只组装，不做跨聚合 JOIN）。
        var ids=rows.stream().map(row->((Number)row.get("copyId")).longValue()).toList();
        if(!ids.isEmpty()) {
            var events=jdbc.queryForList(
                    "SELECT resource_id AS copyId,action_type AS action,operator,operate_time AS time"
                        + " FROM engineering_resource_maintenance WHERE resource_type='FILM_COPY'"
                        + " AND action_type IN ('ISSUE','RECEIVE') AND resource_id IN ("+marks(ids.size())+")"
                        + " ORDER BY maintenance_id", ids.toArray());
            for(var event:events) {
                long copyId=((Number)event.get("copyId")).longValue();
                for(var row:rows) {
                    if(((Number)row.get("copyId")).longValue()!=copyId) continue;
                    if("ISSUE".equals(event.get("action"))) {
                        row.put("issuedTime",event.get("time"));
                        row.put("issuedBy",event.get("operator"));
                    } else {
                        row.put("receivedBy",event.get("operator"));
                    }
                }
            }
        }
        return rows;
    }

    /** 档案/拼版显示名只补本页ID，替代列表中的跨聚合JOIN。 */
    private void attachCopySources(List<Map<String, Object>> rows) {
        var filmIds = rows.stream().map(row -> row.get("filmId")).filter(Objects::nonNull).distinct().toList();
        var impositionIds = rows.stream().map(row -> row.get("impositionId")).filter(Objects::nonNull).distinct().toList();
        Map<Long, Map<String, Object>> films = new HashMap<>(), impositions = new HashMap<>();
        if (!filmIds.isEmpty()) for (var row : jdbc.queryForList("SELECT film_id AS id,film_no AS no,name FROM film WHERE film_id IN (" + marks(filmIds.size()) + ")", filmIds.toArray()))
            films.put(((Number) row.get("id")).longValue(), row);
        if (!impositionIds.isEmpty()) for (var row : jdbc.queryForList("SELECT imposition_id AS id,imposition_no AS no,name FROM film_imposition WHERE imposition_id IN (" + marks(impositionIds.size()) + ")", impositionIds.toArray()))
            impositions.put(((Number) row.get("id")).longValue(), row);
        for (var row : rows) {
            var film = row.get("filmId") instanceof Number id ? films.get(id.longValue()) : null;
            var imposition = row.get("impositionId") instanceof Number id ? impositions.get(id.longValue()) : null;
            row.put("filmNo", film == null ? null : film.get("no"));
            row.put("filmName", film == null ? null : film.get("name"));
            row.put("impositionNo", imposition == null ? null : imposition.get("no"));
            row.put("impositionName", imposition == null ? null : imposition.get("name"));
        }
    }

    /** 读模型展示（dev-20261216-031）：按 location_id 批量回填库位编码/名称（单表 IN，跨聚合不 JOIN）。 */
    private void attachLocationLabels(List<Map<String, Object>> rows) {
        var ids = rows.stream()
                .map(row -> row.get("locationId"))
                .filter(Number.class::isInstance)
                .map(value -> ((Number) value).longValue())
                .distinct()
                .toList();
        if (ids.isEmpty()) return;
        Map<Long, Map<String, Object>> labels = new HashMap<>();
        for (var row : jdbc.queryForList(
                "SELECT location_id AS locationId,location_code AS locationCode,location_name AS locationName"
                        + " FROM inventory_storage_location WHERE location_id IN (" + marks(ids.size()) + ")",
                ids.toArray()))
            labels.put(((Number) row.get("locationId")).longValue(), row);
        for (var row : rows) {
            if (!(row.get("locationId") instanceof Number id)) continue;
            var label = labels.get(id.longValue());
            if (label == null) continue;
            row.put("locationCode", label.get("locationCode"));
            row.put("locationName", label.get("locationName"));
        }
    }

    long copyCountAll(String keyword, String status, Long filmId) {
        return copyCountAll(keyword, status, filmId, null);
    }

    long copyCountAll(String keyword, String status, Long filmId, Long impositionId) {
        return copyCountAll(copyListFilter(keyword, status, filmId, impositionId, null));
    }

    long copyCountAll(CopyListFilter filter) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM film_copy c" + filter.where(), Long.class, filter.args().toArray());
        return count == null ? 0L : count;
    }

    /**
     * 实体片覆盖色版（任务码 dev-20261208-149）：列表直接回填覆盖色版与所属产品。
     * 读模型三表 JOIN：film_copy_style（PK copy_id,style_id）→ style（PK）→ product（PK），
     * 只在 copy_id IN 的有限集合上关联；用于列表展示，不做任何写入。
     */
    Map<Long, List<Map<String, Object>>> coversOfCopies(Collection<Long> copyIds) {
        Map<Long, List<Map<String, Object>>> found = new LinkedHashMap<>();
        if (copyIds == null || copyIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList("""
                SELECT cs.copy_id AS copyId, s.style_id AS styleId, s.style_no AS styleNo, s.name,
                       s.color_no AS colorNo, s.product_id AS productId,
                       p.product_code AS productCode, p.product_name AS productName
                  FROM film_copy_style cs
                  JOIN style s ON s.style_id=cs.style_id
                  LEFT JOIN product p ON p.product_id=s.product_id
                 WHERE cs.copy_id IN (""" + marks(copyIds.size()) + ") ORDER BY cs.copy_id, s.style_no",
                copyIds.toArray()))
            found.computeIfAbsent(((Number) row.get("copyId")).longValue(), key -> new ArrayList<>()).add(row);
        return found;
    }

    Map<String, Object> copy(long copyId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT copy_id AS copyId, copy_no AS copyNo, film_id AS filmId, status,
                   parent_copy_id AS parentCopyId, design_file_id AS designFileId, lock_version AS revision
            FROM film_copy WHERE copy_id=?
            """, copyId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Map<String, Object>> copiesOfFilm(long filmId) {
        var rows = jdbc.queryForList("""
            SELECT copy_id AS copyId, copy_no AS copyNo, film_id AS filmId, status, location,
                   location_id AS locationId, slot_no AS slotNo, size,request_id AS requestId,lock_version AS revision,
                   material, thickness_mm AS thicknessMm, parent_copy_id AS parentCopyId,
                   design_file_id AS designFileId, lock_version AS revision
            FROM film_copy WHERE film_id=? ORDER BY copy_id
            """, filmId);
        attachLocationLabels(rows);
        return rows;
    }

    Map<Long, Integer> styleCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, COUNT(*) AS c FROM film_style_rel WHERE film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    Map<Long, Integer> childCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT parent_film_id AS filmId, COUNT(*) AS c FROM film WHERE parent_film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY parent_film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    /** 菲林片记录数，申请建片即计入；终态记录保留，和按film_id筛选的片列表同口径。 */
    Map<Long, Integer> copyCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, COUNT(*) AS c FROM film_copy WHERE film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    /** 未回齐的出片申请数（PENDING/PARTIAL），列表回片入口判据。 */
    Map<Long, Integer> openRequestCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT biz_id AS filmId, COUNT(*) AS c FROM biz_request WHERE biz_type='PRINT_FILM'"
                        + " AND status IN ('PENDING','PARTIAL') AND biz_id IN (" + marks(filmIds.size())
                        + ") GROUP BY biz_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    /** 含子档案的样式数（递归 CTE：单表树 + 样式关联），出片入口判据。 */
    Map<Long, Integer> subtreeStyleCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        String in = marks(filmIds.size());
        for (Map<String, Object> row : jdbc.queryForList("""
                WITH RECURSIVE tree AS (
                    SELECT film_id AS rootId, film_id FROM film WHERE film_id IN (""" + in + """
                    )
                    UNION ALL
                    SELECT t.rootId, f.film_id FROM film f JOIN tree t ON f.parent_film_id=t.film_id
                )
                SELECT t.rootId AS filmId, COUNT(*) AS c
                FROM tree t JOIN film_style_rel r ON r.film_id=t.film_id
                GROUP BY t.rootId
                """, filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    List<Long> styleIdsOfFilms(Collection<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT DISTINCT style_id FROM film_style_rel WHERE film_id IN ("
                + marks(filmIds.size()) + ")", Long.class, filmIds.toArray());
    }

    List<Map<String, Object>> stylesByIds(Collection<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT style_id AS styleId, style_no AS styleNo, name, status FROM style WHERE style_id IN ("
                + marks(styleIds.size()) + ")", styleIds.toArray());
    }

    List<Map<String, Object>> requests(String bizType, long bizId) {
        return jdbc.queryForList("""
            SELECT request_id AS requestId, request_no AS requestNo, biz_type AS bizType, biz_id AS bizId,
                   quantity, unit, due_date AS dueDate, status, remark, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime
            FROM biz_request WHERE biz_type=? AND biz_id=? ORDER BY request_id DESC
            """, bizType, bizId);
    }

    Map<String, Object> request(long requestId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT request_id AS requestId, request_no AS requestNo, biz_type AS bizType, biz_id AS bizId,
                   quantity, status, lock_version AS revision
            FROM biz_request WHERE request_id=?
            """, requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
