package com.jjx.engineering.image;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 工程图片读模型：只做单表查询与批量 IN 组装，不跨聚合 JOIN。 */
@Repository
@RequiredArgsConstructor
public class EngineeringImageQuery {
    private final JdbcTemplate jdbc;

    public Map<String, Object> product(long productId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT product_id AS productId,product_code AS productCode,machine_model AS machineModel "
                        + "FROM product WHERE product_id=?", productId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 工程技术资料全部叶子类型（含停用，历史文件仍要能显示标签）；带新图片规则字段。
     * 三级树（dev-20261211-019）：递归取 ENGINEERING_DOC 全部后代，只返回叶子（分组节点不是上传类型）。
     */
    public List<Map<String, Object>> documentTypes() {
        return jdbc.queryForList(
                "WITH RECURSIVE eng (type_id) AS ("
                        + "SELECT type_id FROM sys_attachment_type WHERE type_code='ENGINEERING_DOC' AND deleted=0 "
                        + "UNION ALL "
                        + "SELECT c.type_id FROM sys_attachment_type c JOIN eng p ON c.parent_id=p.type_id WHERE c.deleted=0) "
                        + "SELECT t.type_code AS itemKey,t.type_name AS label,t.hidden AS hidden,"
                        + "t.category_name AS categoryName,t.sub_type_name AS subTypeName,t.group_no AS groupNo,"
                        + "t.required_level AS requiredLevel,t.allow_multi AS allowMulti,t.dup_policy AS dupPolicy,"
                        + "t.default_print AS defaultPrint,t.print_module AS printModule,t.print_position AS printPosition,"
                        + "t.legacy AS legacy "
                        + "FROM sys_attachment_type t "
                        + "WHERE t.deleted=0 AND t.type_id IN (SELECT type_id FROM eng) "
                        + "AND NOT EXISTS (SELECT 1 FROM sys_attachment_type c WHERE c.parent_id=t.type_id AND c.deleted=0) "
                        + "ORDER BY t.sort_order,t.type_id");
    }

    /**
     * 产品当前工艺路线里实际存在的作业组（PANEL/UP_LINE/DOWN_LINE）。
     * 口径（dev-20261211-012）：重新组装（major_category=ASSEMBLY，含历史 NULL）或印刷（PRINT）
     * 任一有该组行即算存在；其它大类不计入。当前只有这两类，显式写出避免以后新增大类时误算。
     */
    public List<String> routeCategories(long productId) {
        return jdbc.queryForList(
                "SELECT DISTINCT i.process_category AS category "
                        + "FROM engineering_routing r JOIN engineering_routing_item i ON i.routing_id=r.routing_id "
                        + "WHERE r.product_id=? AND r.is_current=1 "
                        + "AND COALESCE(i.major_category,'ASSEMBLY') IN ('ASSEMBLY','PRINT') "
                        + "AND i.process_category IS NOT NULL AND i.process_category<>''", String.class, productId);
    }

    /** 产品/作业规范引用：2 表 JOIN（引用 + 附件），均在同一附件聚合内。 */
    public List<Map<String, Object>> refs(long productId) {
        return jdbc.queryForList(
                "SELECT a.id AS attachmentId,r.document_type AS documentType,r.display_name AS displayName,"
                        + "a.file_name AS fileName,a.file_size AS fileSize,a.file_type AS fileType,"
                        + "a.image_width AS imageWidth,a.image_height AS imageHeight,"
                        + "DATE_FORMAT(a.create_time,'%Y-%m-%d %H:%i') AS createdAt,r.source_type AS refSource,r.sort_order AS sortOrder "
                        + "FROM sys_attachment_ref r JOIN sys_attachment a ON a.id=r.attachment_id AND a.deleted=0 "
                        + "WHERE r.deleted=0 AND (r.ref_state IS NULL OR r.ref_state<>'draft') AND r.product_id=? "
                        + "AND r.source_type IN ('product','work_spec') "
                        + "ORDER BY r.sort_order,r.id", productId);
    }

    public List<Map<String, Object>> styles(long productId) {
        return jdbc.queryForList(
                "SELECT style_id AS styleId,style_no AS styleNo,name,image_file_id AS fileId "
                        + "FROM style WHERE product_id=? AND image_file_id IS NOT NULL ORDER BY style_no", productId);
    }

    /** 菲林设计图：film + film_style_rel 两表，按样式反查。 */
    public List<Map<String, Object>> films(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList(
                "SELECT f.film_id AS filmId,f.film_no AS filmNo,f.name,f.design_file_id AS fileId "
                        + "FROM film f JOIN film_style_rel r ON r.film_id=f.film_id WHERE r.style_id IN (" + marks(styleIds.size()) + ") "
                        + "ORDER BY f.film_no", styleIds.toArray());
    }

    /** 刀模：刀模 + 资源产品关联两表；机种号与产品 id 任一命中即算该产品的刀模。 */
    public List<Map<String, Object>> dies(long productId, String machineModel) {
        String model = machineModel == null ? "" : machineModel;
        return jdbc.queryForList(
                "SELECT d.die_id AS dieId,d.die_no AS dieNo,d.die_name AS dieName FROM engineering_die d "
                        + "JOIN engineering_resource_product_rel r ON r.resource_id=d.die_id AND r.resource_type='DIE' AND r.is_active=1 "
                        + "WHERE d.del_flag='0' AND (r.product_id=? OR (r.machine_model IS NOT NULL AND r.machine_model=?)) "
                        + "ORDER BY d.die_no", productId, model);
    }

    public List<Map<String, Object>> attachments(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return jdbc.queryForList(
                "SELECT id,file_name AS fileName,file_size AS fileSize,file_type AS fileType,"
                        + "image_width AS imageWidth,image_height AS imageHeight,"
                        + "DATE_FORMAT(create_time,'%Y-%m-%d %H:%i') AS createdAt FROM sys_attachment "
                        + "WHERE deleted=0 AND id IN (" + marks(ids.size()) + ")", ids.toArray());
    }

    public List<Map<String, Object>> attachmentsByBiz(String bizType, List<Long> bizIds) {
        if (bizIds == null || bizIds.isEmpty()) return List.of();
        return jdbc.queryForList(
                "SELECT id,biz_id AS bizId,file_name AS fileName,file_size AS fileSize,file_type AS fileType,"
                        + "drawing_no AS drawingNo,file_role AS fileRole,"
                        + "image_width AS imageWidth,image_height AS imageHeight,"
                        + "DATE_FORMAT(create_time,'%Y-%m-%d %H:%i') AS createdAt FROM sys_attachment "
                        + "WHERE deleted=0 AND biz_type=? AND biz_id IN (" + marks(bizIds.size()) + ") ORDER BY id",
                concat(bizType, bizIds));
    }

    private static String marks(int size) {
        return String.join(",", Collections.nCopies(size, "?"));
    }

    private static Object[] concat(Object first, List<?> rest) {
        Object[] out = new Object[rest.size() + 1];
        out[0] = first;
        for (int i = 0; i < rest.size(); i++) out[i + 1] = rest.get(i);
        return out;
    }
}
