package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.vo.EngineeringFilmVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class ArtworkRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public long artworkIdForVersion(long versionId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var ids=jdbc.queryForList("SELECT artwork_id FROM print_artwork_version WHERE version_id=?",Long.class,versionId);
        if(ids.isEmpty()) throw new BusinessException(404,"菲林版本不存在");
        return ids.getFirst();
    }

    @Transactional(readOnly = true)
    public ArtworkView detail(long id) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var headers = jdbc.queryForList("SELECT * FROM print_artwork WHERE artwork_id=?", id);
        if (headers.isEmpty()) throw new BusinessException(404, "图案不存在");
        var header = headers.get(0);
        var products = jdbc.queryForList("""
            SELECT product_id FROM engineering_resource_product_rel
            WHERE resource_type='ARTWORK' AND resource_id=? AND is_active=1 ORDER BY product_id
            """, Long.class, id);
        // 样式已迁到 print_style（迁移 404，dev-20261201-004）。DataClassRowMapper 会把记录构造参数名
        // 当成结果集列名去 findColumn，ArtworkView.Version 仍带 stylesJson 分量，故这里必须以同名列占位，
        // 否则映射阶段抛 SQLSyntaxErrorException: Column 'styles_json' not found（表现为 bad SQL grammar）。
        // 占位值恒为 null，真实样式由下面的 stylesJsonByVersion 从 print_style 回填，不读旧列。
        var loaded = jdbc.query("""
            SELECT v.version_id,v.version_no,v.status,v.drawing_file_id,v.technical_spec,v.designer_id,
                   v.approved_by,v.approved_time,v.released_by,v.released_time,v.lock_version AS revision,
                   NULLIF(JSON_UNQUOTE(JSON_EXTRACT(m.result_snapshot,'$.controlledContent.contentDigest')),'null') AS content_digest,
                   JSON_UNQUOTE(JSON_EXTRACT(m.result_snapshot,'$.controlledContent.algorithm')) AS content_algorithm,
                   NULLIF(JSON_UNQUOTE(JSON_EXTRACT(m.result_snapshot,'$.controlledContent.drawingSha256')),'null') AS drawing_sha256,
                   att.file_name AS drawing_file_name,att.file_type AS drawing_file_type,
                   NULL AS styles_json,
                   JSON_EXTRACT(origin.result_snapshot,'$.sourceVersionId') AS source_version_id,
                   JSON_UNQUOTE(JSON_EXTRACT(origin.result_snapshot,'$.sourceArtworkNo')) AS source_artwork_no,
                   JSON_UNQUOTE(JSON_EXTRACT(origin.result_snapshot,'$.sourceVersionNo')) AS source_version_no,
                   JSON_UNQUOTE(JSON_EXTRACT(origin.result_snapshot,'$.derivationReason')) AS derivation_reason
            FROM print_artwork_version v
            LEFT JOIN sys_attachment att ON att.id=v.drawing_file_id
            LEFT JOIN engineering_resource_maintenance origin ON origin.maintenance_id=(
                SELECT MAX(o.maintenance_id) FROM engineering_resource_maintenance o
                WHERE o.resource_type='ARTWORK_VERSION' AND o.resource_id=v.version_id
                  AND o.action_type IN ('reviseVersion','copyArtwork') AND o.result_snapshot IS NOT NULL)
            LEFT JOIN engineering_resource_maintenance m ON m.maintenance_id=(
                SELECT MAX(x.maintenance_id) FROM engineering_resource_maintenance x
                WHERE x.resource_type='ARTWORK_VERSION' AND x.resource_id=v.version_id AND x.action_type='release'
                AND x.result_snapshot IS NOT NULL)
            WHERE v.artwork_id=? ORDER BY v.version_id
            """, new DataClassRowMapper<>(ArtworkView.Version.class), id);
        // 样式只存 print_style，明细接口按版本拼回 stylesJson，前端契约不变。
        var stylesByVersion = stylesJsonByVersion(id);
        var versions = loaded.stream().map(v -> {
            String stylesJson = stylesByVersion.get(v.versionId());
            return stylesJson == null ? v : v.withStylesJson(stylesJson);
        }).toList();
        boolean requestsReady=FilmRequestService.schemaReady(jdbc);
        // 实体片不带版本，按「覆盖图案」关联；一张片可覆盖多个图案（dev-20261201-018）。
        var films = jdbc.query("""
            SELECT f.film_id,f.print_film_id,f.film_no,f.location,f.status,f.material,f.thickness_mm,
                   f.size,f.output_time,f.destroy_time,f.lock_version AS revision,%s AS film_request_id
            FROM print_film_copy f JOIN print_film_copy_pattern p ON p.copy_id=f.film_id
            WHERE p.artwork_id=? AND f.status IN ('AVAILABLE','REMAINING','ARCHIVED','DESTROYED') ORDER BY f.film_id
            """.formatted(requestsReady ? "f.film_request_id" : "NULL"), new DataClassRowMapper<>(ArtworkView.Film.class), id);
        return new ArtworkView(id, (String) header.get("artwork_no"), (String) header.get("name"),
            (String) header.get("purpose"), (String) header.get("family"), (String) header.get("set_code"),
            (Long) header.get("sample_order_id"), (Long) header.get("default_version_id"),
            ((Number) header.get("lock_version")).intValue(), products, versions, films, productText(id));
    }

    /** 版本样式行转 stylesJson；无样式的版本返回空，调用方保留 null 语义。 */
    private Map<Long,String> stylesJsonByVersion(long artworkId) {
        Map<Long,ArrayNode> grouped=new LinkedHashMap<>();
        for(var row:jdbc.queryForList("""
            SELECT version_id,style_no,name,color_no,ink_no,ink_material_id,print_side,finish,mesh
            FROM print_style WHERE artwork_id=? ORDER BY version_id,style_id
            """,artworkId)) {
            long versionId=((Number)row.get("version_id")).longValue();
            grouped.computeIfAbsent(versionId,key->json.createArrayNode()).add(PrintStyleService.styleNode(json,row));
        }
        Map<Long,String> styles=new HashMap<>();
        grouped.forEach((versionId,rows)->styles.put(versionId,rows.toString()));
        return styles;
    }

    /** P06/M1：图案分页列表（只读）。keyword 匹配图案编号/名称；status 匹配“存在该状态版本”。 */
    @Transactional(readOnly = true)
    public Map<String, Object> listArtworks(String keyword, String family, String status, int pageNum, int pageSize) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        return listArtworks(keyword,family,status,null,false,false,false,pageNum,pageSize);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> listArtworks(String keyword,String family,String status,String latestStatus,
            boolean withoutVersion,boolean pendingOnly,boolean overdueOnly,int pageNum,int pageSize) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        StringBuilder where = new StringBuilder(" WHERE 1=1 ");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append("""
                AND (a.artwork_no LIKE ? OR a.name LIKE ? OR EXISTS (
                    SELECT 1 FROM engineering_resource_product_rel rel JOIN product p ON p.product_id=rel.product_id
                    WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1
                      AND (p.product_code LIKE ? OR p.product_name LIKE ?)))
                """);
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (family != null && !family.isBlank()) {
            where.append(" AND a.family=?");
            args.add(family);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM print_artwork_version x WHERE x.artwork_id=a.artwork_id AND x.status=?)");
            args.add(status);
        }
        if(latestStatus!=null && !latestStatus.isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM print_artwork_version latest WHERE latest.artwork_id=a.artwork_id AND latest.status=? AND latest.version_id=(SELECT MAX(x.version_id) FROM print_artwork_version x WHERE x.artwork_id=a.artwork_id))");
            args.add(latestStatus);
        }
        if(withoutVersion) where.append(" AND NOT EXISTS (SELECT 1 FROM print_artwork_version v WHERE v.artwork_id=a.artwork_id)");
        boolean requestsReady=FilmRequestService.schemaReady(jdbc);
        if(pendingOnly || overdueOnly) {
            if(!requestsReady) throw new BusinessException(409,"出片申请结构尚未部署，无法筛选待回片");
            where.append(" AND EXISTS (SELECT 1 FROM print_film_request r WHERE r.film_id IN (SELECT film_id FROM print_film_pattern WHERE artwork_id=a.artwork_id) AND r.requested_quantity>(SELECT COUNT(*) FROM print_film_copy c WHERE c.film_request_id=r.request_id)");
            if(overdueOnly) where.append(" AND r.due_date<CURRENT_DATE");
            where.append(")");
        }
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM print_artwork a" + where, Integer.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNum - 1) * pageSize);
        String pending=requestsReady ? """
            (SELECT COALESCE(SUM(r.requested_quantity-(SELECT COUNT(*) FROM print_film_copy c WHERE c.film_request_id=r.request_id)),0)
             FROM print_film_request r WHERE r.film_id IN (SELECT film_id FROM print_film_pattern WHERE artwork_id=a.artwork_id))
            """ : "NULL";
        String overdue=requestsReady ? """
            (SELECT COALESCE(SUM(GREATEST(0,r.requested_quantity-(SELECT COUNT(*) FROM print_film_copy c WHERE c.film_request_id=r.request_id))),0)
             FROM print_film_request r WHERE r.film_id IN (SELECT film_id FROM print_film_pattern WHERE artwork_id=a.artwork_id) AND r.due_date<CURRENT_DATE)
            """ : "NULL";
        var rows = jdbc.queryForList("""
            SELECT a.artwork_id AS artworkId, a.artwork_no AS artworkNo, a.name, a.purpose, a.family,
                   a.set_code AS setCode, a.default_version_id AS defaultVersionId, dv.version_no AS defaultVersionNo,
                   (SELECT COUNT(*) FROM print_artwork_version v WHERE v.artwork_id=a.artwork_id) AS versionCount,
                   (SELECT COUNT(*) FROM print_artwork_version v WHERE v.artwork_id=a.artwork_id AND v.status='RELEASED') AS releasedVersionCount,
                   lv.version_id AS latestVersionId,lv.version_no AS latestVersionNo,lv.status AS latestStatus,
                   (SELECT COUNT(*) FROM print_film_copy f JOIN print_film_copy_pattern cp ON cp.copy_id=f.film_id
                    WHERE cp.artwork_id=a.artwork_id AND f.status IN ('AVAILABLE','REMAINING','ARCHIVED','DESTROYED')) AS copyCount,
                   %s AS pendingFilmCount,%s AS overdueFilmCount,
                   (SELECT GROUP_CONCAT(CONCAT(p.product_code,' ',p.product_name) ORDER BY p.product_code SEPARATOR ' / ')
                    FROM engineering_resource_product_rel rel JOIN product p ON p.product_id=rel.product_id
                    WHERE rel.resource_type='ARTWORK' AND rel.resource_id=a.artwork_id AND rel.is_active=1) AS productsText,
                   a.update_time AS updateTime
            FROM print_artwork a
            LEFT JOIN print_artwork_version dv ON dv.version_id=a.default_version_id
            LEFT JOIN print_artwork_version lv ON lv.version_id=(SELECT MAX(v.version_id) FROM print_artwork_version v WHERE v.artwork_id=a.artwork_id)
            """.formatted(pending,overdue) + where + " ORDER BY a.update_time IS NULL, a.update_time DESC, a.artwork_id DESC LIMIT ? OFFSET ?",
            pageArgs.toArray());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", rows);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    private String productText(long artworkId) {
        return jdbc.queryForObject("""
            SELECT GROUP_CONCAT(CONCAT(p.product_code,' ',p.product_name) ORDER BY p.product_code SEPARATOR ' / ')
            FROM engineering_resource_product_rel rel JOIN product p ON p.product_id=rel.product_id
            WHERE rel.resource_type='ARTWORK' AND rel.resource_id=? AND rel.is_active=1
            """,String.class,artworkId);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> listFilms(String keyword,String family,String status,int pageNum,int pageSize) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        // 实体片不带版本：按覆盖图案关联，版本字段取该图案默认版本（展示用）。
        String from=" FROM print_film_copy f JOIN print_film_copy_pattern cp ON cp.copy_id=f.film_id JOIN print_artwork a ON a.artwork_id=cp.artwork_id LEFT JOIN print_artwork_version v ON v.version_id=a.default_version_id";
        StringBuilder where=new StringBuilder(" WHERE 1=1");
        List<Object> args=new ArrayList<>();
        if(keyword!=null && !keyword.isBlank()) {
            where.append(" AND (f.film_no LIKE ? OR a.artwork_no LIKE ? OR a.name LIKE ? OR v.version_no LIKE ? OR f.location LIKE ?)");
            for(int i=0;i<5;i++) args.add("%"+keyword.trim()+"%");
        }
        if(family!=null && !family.isBlank()) { where.append(" AND a.family=?"); args.add(family); }
        if(status!=null && !status.isBlank()) { where.append(" AND f.status=?"); args.add(status); }
        Long total=jdbc.queryForObject("SELECT COUNT(*)"+from+where,Long.class,args.toArray());
        List<Object> pageArgs=new ArrayList<>(args);pageArgs.add(pageSize);pageArgs.add((pageNum-1)*pageSize);
        var rows=jdbc.queryForList("""
            SELECT f.film_id AS filmId,f.film_no AS filmNo,v.version_id AS versionId,
                   a.artwork_id AS artworkId,a.artwork_no AS artworkNo,a.name,a.family,v.version_no AS versionNo,
                   f.status,f.location,f.material,f.thickness_mm AS thicknessMm,f.size,f.output_time AS outputTime,
                   f.lock_version AS revision,
                   (SELECT JSON_UNQUOTE(JSON_EXTRACT(m.result_snapshot,'$.dueDate'))
                      FROM engineering_resource_maintenance m WHERE m.resource_type='FILM_COPY'
                      AND m.resource_id=f.film_id AND m.action_type='requestDetails' ORDER BY m.maintenance_id DESC LIMIT 1) AS dueDate
            """+from+where+" ORDER BY f.film_id DESC LIMIT ? OFFSET ?",pageArgs.toArray());
        return Map.of("records",rows,"total",total==null ? 0 : total);
    }

    public List<EngineeringFilmVO> productVersions(long productId, boolean currentOnly) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        return jdbc.query("""
            SELECT a.artwork_id,a.artwork_no AS film_code,a.name AS film_name,a.family AS film_type,
                   r.product_id,v.version_id,v.version_no AS version,v.status AS version_status,
                   v.technical_spec,v.drawing_file_id AS file_id,
                   IF(a.default_version_id=v.version_id,1,0) AS is_current
            FROM engineering_resource_product_rel r
            JOIN print_artwork a ON a.artwork_id=r.resource_id
            JOIN print_artwork_version v ON v.artwork_id=a.artwork_id
            WHERE r.resource_type='ARTWORK' AND r.product_id=? AND r.is_active=1
              AND (?=0 OR a.default_version_id=v.version_id)
            ORDER BY a.artwork_no,v.version_id
            """, new BeanPropertyRowMapper<>(EngineeringFilmVO.class), productId, currentOnly);
    }
}
