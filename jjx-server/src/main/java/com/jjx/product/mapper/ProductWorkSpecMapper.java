package com.jjx.product.mapper;

import org.apache.ibatis.annotations.*;
import org.apache.ibatis.builder.annotation.ProviderContext;
import java.util.Map;
import java.util.List;

/** 独立字段更新，普通产品编辑不会覆写工程规范。 */
@Mapper
public interface ProductWorkSpecMapper {
    @Select("SELECT COUNT(*) FROM product WHERE product_id = #{id}")
    int exists(Long id);

    @Select("SELECT CAST(work_spec_json AS CHAR) FROM product WHERE product_id = #{id}")
    String readLegacy(@Param("id") Long id);

    /** 草稿/待审核版本行的正文快照（dev-20261210-003：草稿改为版本行，与定版同构）。 */
    @Select("SELECT CAST(i.snapshot_json AS CHAR) FROM product_work_spec_version v "
        + "JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON' "
        + "WHERE v.product_id=#{id} AND v.status IN ('DRAFT','PENDING') AND v.deleted=0 "
        + "ORDER BY v.id DESC LIMIT 1")
    String readDraft(@Param("id") Long id);

    default String read(Long id) {
        String draft = readDraft(id);
        return draft != null ? draft : readLegacy(id);
    }

    /** 列表一次读取当前工作态，调用方须传入非空产品 ID 集合。 */
    @Select("""
        <script>
        SELECT v.product_id AS productId, CAST(i.snapshot_json AS CHAR) AS workSpecJson
        FROM product_work_spec_version v
        JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON'
        WHERE v.status IN ('DRAFT','PENDING') AND v.deleted=0 AND v.product_id IN
        <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
        </script>
        """)
    List<Map<String, Object>> readBatchDraft(@Param("productIds") List<Long> productIds);

    @Select("""
        <script>
        SELECT product_id AS productId, CAST(work_spec_json AS CHAR) AS workSpecJson
        FROM product WHERE product_id IN
        <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
        </script>
        """)
    List<Map<String, Object>> readBatchLegacy(@Param("productIds") List<Long> productIds);

    /** 每个产品只取最新已发布版本（published_at DESC, id DESC），不返回历史版本。 */
    @Select("""
        <script>
        SELECT t.productId, t.workSpecJson FROM (
          SELECT v.product_id AS productId, CAST(i.snapshot_json AS CHAR) AS workSpecJson,
                 ROW_NUMBER() OVER (PARTITION BY v.product_id ORDER BY v.published_at DESC, v.id DESC) AS rn
          FROM product_work_spec_version v
          JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON'
          WHERE v.status='PUBLISHED' AND v.deleted=0 AND v.product_id IN
          <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
        ) t
        WHERE t.rn = 1
        </script>
        """)
    List<Map<String, Object>> readBatchPublished(@Param("productIds") List<Long> productIds);

    /** 列表判断是否存在草稿/待审核版本行；无行时无需比较工作态快照。 */
    @Select("""
        <script>
        SELECT DISTINCT product_id AS productId
        FROM product_work_spec_version
        WHERE status IN ('DRAFT','PENDING') AND deleted=0 AND product_id IN
        <foreach collection="productIds" item="id" open="(" separator="," close=")">#{id}</foreach>
        </script>
        """)
    List<Long> readBatchDraftProductIds(@Param("productIds") List<Long> productIds);

    default List<Map<String, Object>> readBatch(List<Long> productIds) {
        Map<Long, String> merged = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : readBatchDraft(productIds)) {
            Object id = row.get("productId");
            Object value = row.get("workSpecJson");
            if (id instanceof Number number && value != null) merged.put(number.longValue(), String.valueOf(value));
        }
        for (Map<String, Object> row : readBatchPublished(productIds)) {
            Object id = row.get("productId");
            Object value = row.get("workSpecJson");
            if (id instanceof Number number && value != null) merged.putIfAbsent(number.longValue(), String.valueOf(value));
        }
        for (Map<String, Object> row : readBatchLegacy(productIds)) {
            Object id = row.get("productId");
            Object value = row.get("workSpecJson");
            if (id instanceof Number number && value != null) merged.putIfAbsent(number.longValue(), String.valueOf(value));
        }
        List<Map<String, Object>> result = new java.util.ArrayList<>();
        merged.forEach((id, value) -> result.add(Map.of("productId", id, "workSpecJson", value)));
        return result;
    }

    /**
     * 列表筛选读模型（任务码 dev-20261211-026）：产品聚合内，按候选产品过滤后只投影工作态派生字段，不下发整份 JSON。
     * 关联列走 product_work_spec_version.idx_product(product_id) 与 product_work_spec_item.idx_version(spec_version_id)。
     */
    @SelectProvider(type = WorkSpecListSql.class, method = "candidateStates")
    List<Map<String, Object>> candidateStates(@Param("customerId") Long customerId,
                                              @Param("productCode") String productCode,
                                              @Param("productName") String productName);

    @SelectProvider(type = WorkSpecListSql.class, method = "filterPageIds")
    List<Long> filterPageIds(@Param("customerId") Long customerId,
                             @Param("productCode") String productCode,
                             @Param("productName") String productName,
                             @Param("ownerId") Long ownerId,
                             @Param("status") String status,
                             @Param("limit") int limit,
                             @Param("offset") long offset);

    @SelectProvider(type = WorkSpecListSql.class, method = "countFilterPage")
    long countFilterPage(@Param("customerId") Long customerId,
                         @Param("productCode") String productCode,
                         @Param("productName") String productName,
                         @Param("ownerId") Long ownerId,
                         @Param("status") String status);

    @SelectProvider(type = WorkSpecListSql.class, method = "filterPageCandidateIds")
    List<Long> filterPageCandidateIds(@Param("customerId") Long customerId,
                                      @Param("productCode") String productCode,
                                      @Param("productName") String productName,
                                      @Param("ownerId") Long ownerId);

    @Select("SELECT product_id, work_spec_json FROM product WHERE product_id = #{id} FOR UPDATE")
    Map<String, Object> lock(Long id);

    @Update("UPDATE product_work_spec_item i JOIN product_work_spec_version v ON v.id=i.spec_version_id "
        + "SET i.snapshot_json=#{json} "
        + "WHERE v.product_id=#{id} AND v.status IN ('DRAFT','PENDING') AND v.deleted=0 AND i.resource_type='SPEC_JSON'")
    int writeDraft(@Param("id") Long id, @Param("json") String json);

    @Update("UPDATE product SET work_spec_json = #{json} WHERE product_id = #{id}")
    int writeLegacy(@Param("id") Long id, @Param("json") String json);

    default int write(Long id, String json) {
        int updated = writeDraft(id, json);
        return updated > 0 ? updated : writeLegacy(id, json);
    }

    /** JSON_SET only touches ownership; the predicate is the atomic claim gate. */
    @Update("""
        UPDATE product SET work_spec_json = JSON_SET(COALESCE(work_spec_json, JSON_OBJECT()),
          '$.preparedById', #{ownerId}, '$.preparedByName', #{ownerName}, '$.draftManaged', CAST('true' AS JSON))
        WHERE product_id = #{id}
          AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(work_spec_json, '$.preparedById')), 'null') IN ('null', '0', '')
          AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(work_spec_json, '$.finalizedVersionId')), 'null') = 'null'
        """)
    int claim(@Param("id") Long id, @Param("ownerId") Long ownerId, @Param("ownerName") String ownerName);

    @Select("""
        SELECT u.user_id AS id, COALESCE(NULLIF(u.nick_name,''),u.user_name) AS name
        FROM sys_user u
        WHERE u.del_flag=#{normal} AND u.status=#{normal}
          AND EXISTS (SELECT 1 FROM sys_user_role ur JOIN sys_role r ON r.role_id=ur.role_id
              WHERE ur.user_id=u.user_id AND r.role_key LIKE 'engineering:%'
                AND r.del_flag=#{normal} AND r.status=#{normal})
        ORDER BY u.nick_name,u.user_id
        """)
    List<Map<String, Object>> responsibleUsers(@Param("normal") String normal);

    /** 三级树（dev-20261211-019）：ENGINEERING_DOC 的全部后代叶子都算工程资料类型，分组节点不算。 */
    @Select("""
        WITH RECURSIVE eng (type_id) AS (
          SELECT type_id FROM sys_attachment_type WHERE type_code='ENGINEERING_DOC' AND deleted=0
          UNION ALL
          SELECT c.type_id FROM sys_attachment_type c JOIN eng p ON c.parent_id=p.type_id WHERE c.deleted=0
        )
        SELECT COUNT(*) FROM sys_attachment_type t
        WHERE t.type_code=#{type} AND t.deleted=0 AND t.is_active=1
          AND t.type_id IN (SELECT type_id FROM eng)
          AND NOT EXISTS (SELECT 1 FROM sys_attachment_type c WHERE c.parent_id=t.type_id AND c.deleted=0)
        """)
    int engineeringType(@Param("type") String type);

    /** 图片新规则：该类型的默认打印开关（dev-20261210-030）；无规则返回 null，由调用方回退。 */
    @Select("""
        SELECT t.default_print FROM sys_attachment_type t
        WHERE t.type_code=#{type} AND t.deleted=0 AND t.is_active=1 LIMIT 1
        """)
    Integer typeDefaultPrint(@Param("type") String type);

    /** 作业规范图片展示名落库：只填空名，不覆盖人工命名（dev-20261211-002）。 */
    @Update("""
        UPDATE sys_attachment_ref SET display_name=#{name},update_by=#{operator},update_time=NOW()
        WHERE product_id=#{productId} AND attachment_id=#{attachmentId} AND source_type='work_spec'
          AND deleted=0 AND (display_name IS NULL OR display_name='')
        """)
    int fillWorkSpecDisplayName(@Param("productId") Long productId, @Param("attachmentId") Long attachmentId,
                                @Param("name") String name, @Param("operator") String operator);

    /** 未分类引用（document_type 为空）也要返回文件元数据，否则维护弹窗只剩图标和空文件名（dev-20261211-023）。 */
    @Select("""
        WITH RECURSIVE eng (type_id) AS (
          SELECT type_id FROM sys_attachment_type WHERE type_code='ENGINEERING_DOC' AND deleted=0
          UNION ALL
          SELECT c.type_id FROM sys_attachment_type c JOIN eng p ON c.parent_id=p.type_id WHERE c.deleted=0
        )
        SELECT r.id AS refId,r.source_type AS sourceType,r.attachment_id AS attachmentId,r.document_type AS documentType,
          r.display_name AS displayName,r.remark,r.sort_order AS sortOrder,
          a.file_name AS fileName,a.file_type AS fileType,a.file_size AS fileSize,a.sha256
        FROM sys_attachment_ref r JOIN sys_attachment a ON a.id=r.attachment_id AND a.deleted=0
        LEFT JOIN sys_attachment_type d ON d.type_code=r.document_type AND d.deleted=0
        WHERE r.deleted=0 AND r.ref_state<>'draft' AND r.source_type IN ('product','work_spec') AND r.source_id=#{id}
          AND (r.document_type IS NULL OR d.type_id IN (SELECT type_id FROM eng))
        ORDER BY r.sort_order,r.id
        """)
    List<Map<String, Object>> draftFiles(Long id);

    @Select("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=#{versionId} AND resource_type='DOCSET_JSON' ORDER BY id LIMIT 1")
    String versionSnapshot(Long versionId);

    @Select("SELECT product_id FROM product_work_spec_version WHERE id=#{versionId} AND deleted=0")
    Long versionProduct(Long versionId);

    @Select("""
        SELECT id, COALESCE(NULLIF(real_name, ''), username) AS operatorName,
               DATE_FORMAT(create_time, '%Y-%m-%d %H:%i:%s') AS changedAt, detail
        FROM sys_oper_log
        WHERE biz_type = 'product' AND biz_id = #{productId} AND action = #{action}
          AND status = #{success} AND (#{before} IS NULL OR id < #{before})
        ORDER BY id DESC LIMIT 51
        """)
    List<Map<String, Object>> printRemarksHistory(@Param("productId") String productId,
            @Param("before") Long before, @Param("action") String action, @Param("success") Integer success);

    /** 只投影工程差异，不返回操作日志请求参数或用户隐私字段。 */
    @Select("""
        SELECT l.id, DATE_FORMAT(l.create_time, '%Y-%m-%d') AS changeDate, l.detail,
               CASE WHEN b.bom_id IS NOT NULL THEN CONCAT('BOM ', b.bom_code, ' / ', COALESCE(b.bom_version, ''))
                    ELSE CONCAT('工艺路线 ', r.routing_code, ' / ', COALESCE(r.routing_version, '')) END AS sourceLabel
        FROM sys_oper_log l
        LEFT JOIN engineering_bom b ON l.biz_type = 'bom' AND l.biz_id = CAST(b.bom_id AS CHAR) COLLATE utf8mb4_unicode_ci
             AND b.product_id = #{productId} AND b.approve_status = #{bomApproved} AND l.action = #{bomAction}
        LEFT JOIN engineering_routing r ON l.biz_type = 'routing' AND l.biz_id = CAST(r.routing_id AS CHAR) COLLATE utf8mb4_unicode_ci
             AND r.product_id = #{productId} AND r.approve_status = #{routeApproved} AND l.action = #{routeAction}
        WHERE (b.bom_id IS NOT NULL OR r.routing_id IS NOT NULL)
          AND l.status = #{success} AND l.detail IS NOT NULL
          AND (#{before} IS NULL OR l.id < #{before}) AND (#{onlyId} IS NULL OR l.id = #{onlyId})
        ORDER BY l.id DESC LIMIT 51
        """)
    List<Map<String, Object>> changeSources(@Param("productId") Long productId, @Param("before") Long before,
            @Param("onlyId") Long onlyId, @Param("bomApproved") Integer bomApproved,
            @Param("routeApproved") Integer routeApproved, @Param("bomAction") String bomAction,
            @Param("routeAction") String routeAction, @Param("success") Integer success);
    /** 列表筛选 SQL：与 statuses/filterPage 共用同一有效工作态口径：草稿/待审核 > 最新已发布 > 旧 product.work_spec_json。 */
    class WorkSpecListSql {
        private static final String NUMERIC_TYPES = "('INTEGER','UNSIGNED INTEGER','DOUBLE','DECIMAL')";
        private static final String EFFECTIVE_SPEC = """
            COALESCE(
              (SELECT CASE WHEN i.snapshot_json IS NULL THEN NULL
                           WHEN JSON_VALID(i.snapshot_json) THEN CAST(i.snapshot_json AS CHAR)
                           ELSE '{}' END
                 FROM product_work_spec_version v
                 JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON'
                WHERE v.product_id=p.product_id AND v.status IN ('DRAFT','PENDING') AND v.deleted=0
                ORDER BY v.id DESC LIMIT 1),
              (SELECT CASE WHEN i.snapshot_json IS NULL THEN NULL
                           WHEN JSON_VALID(i.snapshot_json) THEN CAST(i.snapshot_json AS CHAR)
                           ELSE '{}' END
                 FROM product_work_spec_version v
                 JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON'
                WHERE v.product_id=p.product_id AND v.status='PUBLISHED' AND v.deleted=0
                ORDER BY v.published_at DESC, v.id DESC LIMIT 1),
              CAST(p.work_spec_json AS CHAR)
            )
            """;

        public static String candidateStates(ProviderContext context, Map<String, Object> params) {
            return "SELECT t.productId, "
                + numericColumn("preparedById") + " AS preparedById, "
                + stringColumn("preparedByName") + " AS preparedByName, "
                + numericColumn("finalizedVersionId") + " AS finalizedVersionId, "
                + numericColumn("pendingVersionId") + " AS pendingVersionId, "
                + stringColumn("pendingVersionNo") + " AS pendingVersionNo "
                + fromBase(params) + " ORDER BY t.createTime DESC, t.productId DESC";
        }

        public static String filterPageIds(ProviderContext context, Map<String, Object> params) {
            return "SELECT t.productId " + fromBase(params) + filterConditions(params)
                + " ORDER BY t.createTime DESC, t.productId DESC LIMIT #{limit} OFFSET #{offset}";
        }

        public static String countFilterPage(ProviderContext context, Map<String, Object> params) {
            return "SELECT COUNT(*) " + fromBase(params) + filterConditions(params);
        }

        public static String filterPageCandidateIds(ProviderContext context, Map<String, Object> params) {
            return "SELECT t.productId " + fromBase(params) + " WHERE 1=1" + ownerCondition(params)
                + " ORDER BY t.createTime DESC, t.productId DESC";
        }

        private static String fromBase(Map<String, Object> params) {
            StringBuilder sql = new StringBuilder();
            sql.append("FROM (SELECT p.product_id AS productId, p.create_time AS createTime, ")
                .append(EFFECTIVE_SPEC).append(" AS eff FROM product p WHERE 1=1");
            if (params.get("customerId") != null) sql.append(" AND p.customer_id = #{customerId}");
            if (hasText(params.get("productCode")))
                sql.append(" AND p.product_code LIKE CONCAT('%', #{productCode}, '%')");
            if (hasText(params.get("productName")))
                sql.append(" AND p.product_name LIKE CONCAT('%', #{productName}, '%')");
            sql.append(") t");
            return sql.toString();
        }

        private static String filterConditions(Map<String, Object> params) {
            StringBuilder where = new StringBuilder(" WHERE 1=1").append(ownerCondition(params));
            Object status = params.get("status");
            if (!(status instanceof String value) || value.isBlank()) return where.toString();
            switch (value) {
                case "FINALIZED" -> where.append(" AND ").append(numericPresent("$.finalizedVersionId"));
                case "PENDING_REVIEW" -> where.append(" AND ").append(numericPresent("$.pendingVersionId"))
                    .append(" AND ").append(notNumeric("$.finalizedVersionId"));
                case "PREPARING" -> where.append(" AND ").append(numericPresent("$.preparedById"))
                    .append(" AND ").append(notNumeric("$.finalizedVersionId"))
                    .append(" AND ").append(notNumeric("$.pendingVersionId"));
                case "UNPREPARED" -> where.append(" AND ").append(notNumeric("$.preparedById"))
                    .append(" AND ").append(notNumeric("$.finalizedVersionId"));
                default -> { }
            }
            return where.toString();
        }

        private static String ownerCondition(Map<String, Object> params) {
            if (params.get("ownerId") == null) return "";
            return " AND " + numericPresent("$.preparedById")
                + " AND CAST(JSON_UNQUOTE(JSON_EXTRACT(t.eff, '$.preparedById')) AS DECIMAL(30,10)) = #{ownerId}";
        }

        private static String numericColumn(String field) {
            String path = "$." + field;
            return "CASE WHEN " + numericPresent(path)
                + " THEN CAST(JSON_UNQUOTE(JSON_EXTRACT(t.eff, '" + path + "')) AS DECIMAL(30,10)) END";
        }

        private static String stringColumn(String field) {
            String path = "$." + field;
            return "CASE WHEN JSON_TYPE(JSON_EXTRACT(t.eff, '" + path + "')) = 'STRING'"
                + " THEN JSON_UNQUOTE(JSON_EXTRACT(t.eff, '" + path + "')) END";
        }

        private static String numericPresent(String path) {
            return "JSON_TYPE(JSON_EXTRACT(t.eff, '" + path + "')) IN " + NUMERIC_TYPES;
        }

        private static String notNumeric(String path) {
            return "COALESCE(JSON_TYPE(JSON_EXTRACT(t.eff, '" + path + "')), 'NULL') NOT IN " + NUMERIC_TYPES;
        }

        private static boolean hasText(Object value) {
            return value instanceof String text && !text.isBlank();
        }
    }
}
