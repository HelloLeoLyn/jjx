package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 读模型：product_id 唯一键定位主档，master_id/version_no 联合索引分页；素材按主键批量读。 */
@Repository
@RequiredArgsConstructor
public class FilmVersionQuery {
    private final JdbcTemplate jdbc;
    public void requireFile(Object value,String bizType,long bizId,boolean imageOnly) {
        FilmVersionSnapshot.require(value instanceof Number,"样式图片未上传");
        var rows=jdbc.queryForList("SELECT biz_type,biz_id,file_type,deleted,upload_state FROM sys_attachment WHERE id=? FOR SHARE",
                ((Number)value).longValue());
        FilmVersionSnapshot.require(!rows.isEmpty(),"版本图片不存在");
        var row=rows.getFirst();
        Object deleted=row.get("deleted");
        boolean live=Boolean.FALSE.equals(deleted) || deleted instanceof Number n && n.intValue()==0;
        FilmVersionSnapshot.require(live && "BOUND".equals(row.get("upload_state"))
                && bizType.equals(row.get("biz_type")) && row.get("biz_id") instanceof Number owner && owner.longValue()==bizId
                && (!imageOnly || Objects.toString(row.get("file_type"),"").startsWith("image/")),"版本附件无效或归属不符");
    }
    /** 只读附件硬引用；包含草稿和历史版本，解除原素材关系也不能删除冻结图片。 */
    public boolean referencesAttachment(Long id) {
        if(id==null) return false;
        return jdbc.queryForObject("""
            SELECT COUNT(*) FROM film_version
             WHERE JSON_CONTAINS(JSON_EXTRACT(content_snapshot,'$.styles[*].imageFileId'),CAST(? AS JSON))
                OR JSON_EXTRACT(content_snapshot,'$.sourceFilm.designFileId')=CAST(? AS JSON)
            """,Long.class,id.toString(),id.toString())>0;
    }
    /** 行级生效指针：版本号需要 JOIN film_version 单表（version_id 有外键索引）；无指针返回 null 由调用方回退。 */
    public Map<String,Object> effectiveVersion(long masterId,long styleId) {
        var rows=jdbc.queryForList("""
            SELECT c.version_id AS versionId,v.version_no AS versionNo
              FROM film_style_current c
              JOIN film_version v ON v.version_id=c.version_id AND v.master_id=c.master_id
             WHERE c.master_id=? AND c.style_id=?
               AND v.status IN ('PUBLISHED','SUPERSEDED')
            """,masterId,styleId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 回退用：该主档下包含指定样式的已发布版本（每主档唯一约束保证至多一条），无指针时使用。 */
    public List<Map<String,Object>> publishedVersionsForStyle(long masterId,long styleId) {
        return jdbc.queryForList("SELECT version_id AS versionId,version_no AS versionNo"
                + " FROM film_version WHERE master_id=? AND status='PUBLISHED'"
                + " AND JSON_CONTAINS(content_snapshot->'$.styles[*].styleId',CAST(? AS JSON))"
                + " ORDER BY version_no", masterId, Long.toString(styleId));
    }
    /** 错误提示用色版号；查不到退回 #ID，不掩盖真正的生效版本异常。 */
    public String styleNo(long styleId) {
        var rows=jdbc.queryForList("SELECT style_no FROM style WHERE style_id=?",String.class,styleId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 版本 → 产品：同一版本聚合内（film_version/film_master）单次读取，出片解析产品用。 */
    public Long productId(long versionId) {
        var rows=jdbc.queryForList("SELECT m.product_id FROM film_version v JOIN film_master m"
                + " ON m.master_id=v.master_id WHERE v.version_id=?",Long.class,versionId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 按来源档案列出该产品的全部版本；版本身份冻结在 content_snapshot，不追最新。 */
    public List<Map<String,Object>> versionsOfFilm(long filmId) {
        return jdbc.queryForList("""
            SELECT version_id AS versionId,version_no AS versionNo,status,revision,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.productId')) AS productId
              FROM film_version
             WHERE JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.filmId'))=CAST(? AS CHAR)
             ORDER BY version_no DESC
            """,filmId);
    }
    public List<Map<String,Object>> versions(long masterId,int limit,int offset) {
        return jdbc.queryForList("SELECT version_id AS versionId,version_no AS versionNo,status,revision,"
                + "JSON_LENGTH(content_snapshot,'$.styles') AS styleCount,"
                + "create_by AS createBy,create_time AS createTime,update_time AS updateTime,"
                + "published_by AS publishedBy,published_time AS publishedTime"
                + " FROM film_version WHERE master_id=? ORDER BY version_no DESC LIMIT ? OFFSET ?",masterId,limit,offset);
    }
    public long count(long masterId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM film_version WHERE master_id=?",Long.class,masterId);
    }
    public List<Map<String,Object>> styles(List<Long> ids) {
        return jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo,name,product_id AS productId,"
                + "color_no AS colorNo,print_side AS printSide, print_options AS printOptions,finish,mesh,image_file_id AS imageFileId,status,"
                + "lock_version AS revision FROM style WHERE style_id IN (" + FilmQuery.marks(ids.size()) + ") ORDER BY style_id FOR SHARE",
                ids.toArray());
    }
    /** 草稿/新版本展示与发布前刷新色版号；已发布快照不调用、不改写。 */
    public Map<Long,String> styleNos(java.util.Collection<Long> ids) {
        Map<Long,String> result = new LinkedHashMap<>();
        if (ids == null || ids.isEmpty()) return result;
        var keys = new LinkedHashSet<>(ids);
        for (var row : jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo FROM style WHERE style_id IN ("
                + FilmQuery.marks(keys.size()) + ") ORDER BY style_id", keys.toArray()))
            result.put(((Number) row.get("styleId")).longValue(), Objects.toString(row.get("styleNo"), ""));
        return result;
    }
    public Map<String,Object> film(long id) {
        var rows=jdbc.queryForList("SELECT film_id AS filmId,film_no AS filmNo,name AS filmName,design_file_id AS designFileId,"
                + "design_source_json AS designSourceJson,status,lock_version AS revision FROM film WHERE film_id=? FOR SHARE",id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public List<Long> linkedStyles(long filmId) {
        return jdbc.queryForList("SELECT style_id FROM film_style_rel WHERE film_id=? ORDER BY style_id FOR SHARE",Long.class,filmId);
    }
}
