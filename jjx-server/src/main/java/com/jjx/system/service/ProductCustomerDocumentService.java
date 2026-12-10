package com.jjx.system.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 产品客供资料的唯一业务附件入口：只读有效引用，不回退附件表的旧业务归属。 */
@Service
@RequiredArgsConstructor
public class ProductCustomerDocumentService {
    private final JdbcTemplate jdbc;
    private final AttachmentSourcePolicy sources;

    static final String QUERY = """
            SELECT a.id,a.file_name,a.file_path,a.file_size,a.file_type,a.sha256,a.version,
                   a.create_by,a.create_time,a.update_time,
                   r.id AS ref_id,r.source_type AS biz_type,r.source_id AS biz_id,
                   r.product_id,r.product_code,r.document_type AS customer_doc_type,
                   r.display_name,r.sort_order,r.update_time AS ref_update_time,
                   COALESCE(dt.type_name,r.document_type) AS category,
                   CASE r.source_type WHEN 'inquiry' THEN '询价单' WHEN 'quotation' THEN '报价单'
                        WHEN 'sales_order' THEN '销售订单' WHEN 'sample' THEN '样品单' END AS sourceType,
                   CASE r.source_type WHEN 'inquiry' THEN i.inquiry_no WHEN 'quotation' THEN q.quotation_no
                        ELSE o.order_no END AS sourceNo
              FROM sys_attachment_ref r
              JOIN sys_attachment a ON a.id=r.attachment_id AND a.deleted=0
              JOIN product p ON p.product_id=?
                   AND (r.product_id=p.product_id OR (r.product_id IS NULL AND r.product_code=p.product_code))
                   AND (NULLIF(r.product_code,'') IS NULL OR r.product_code=p.product_code)
              LEFT JOIN sys_attachment_type dt ON dt.type_code=r.document_type AND dt.deleted=0
              LEFT JOIN sales_inquiry i ON r.source_type='inquiry' AND r.source_id=i.inquiry_id AND i.deleted=0
              LEFT JOIN sales_quotation q ON r.source_type='quotation' AND r.source_id=q.quotation_id AND q.deleted=0
              LEFT JOIN sales_order o ON r.source_type IN ('sales_order','sample') AND r.source_id=o.order_id AND o.deleted=0
              LEFT JOIN sales_sample_order so ON r.source_id=so.order_id AND so.deleted=0
             WHERE r.deleted=0 AND r.ref_state<>'draft' AND (
                   (i.inquiry_id IS NOT NULL AND (i.product_id=p.product_id OR (i.product_id IS NULL AND i.product_code=p.product_code)))
                OR (q.quotation_id IS NOT NULL AND EXISTS
                    (SELECT 1 FROM sales_quotation_item qi WHERE qi.quotation_id=q.quotation_id
                     AND (qi.product_id=p.product_id OR (qi.product_id IS NULL AND qi.product_code=p.product_code))))
                OR (r.source_type='sales_order' AND o.order_id IS NOT NULL AND so.order_id IS NULL AND EXISTS
                    (SELECT 1 FROM sales_order_product op WHERE op.order_id=o.order_id
                     AND (op.product_id=p.product_id OR (op.product_id IS NULL AND op.product_code=p.product_code))))
                OR (r.source_type='sample' AND o.order_id IS NOT NULL AND so.order_id IS NOT NULL
                    AND (so.product_id=p.product_id OR (so.product_id IS NULL AND so.product_code=p.product_code)))
             )
             ORDER BY a.create_time DESC,r.id DESC
            """;

    /**
     * 产品资料里直接上传的客供件（source_type=product，限客户资料一级分类下的二级类型）。
     * 与单据归集共用同一张读模型：页面、规范预览与发布快照都只读这一处
     * （任务码 dev-20261209-034）。JOIN 仅 ref/attachment/type 三表，类型父级用标量子查询过滤。
     */
    static final String PRODUCT_QUERY = """
            SELECT a.id,a.file_name,a.file_path,a.file_size,a.file_type,a.sha256,a.version,
                   a.create_by,a.create_time,a.update_time,
                   r.id AS ref_id,r.source_type AS biz_type,r.source_id AS biz_id,
                   r.product_id,r.product_code,r.document_type AS customer_doc_type,
                   r.display_name,r.sort_order,r.update_time AS ref_update_time,
                   COALESCE(dt.type_name,r.document_type) AS category,
                   CASE WHEN r.source_no IS NOT NULL AND r.source_no <> ''
                             AND r.source_no <> COALESCE((SELECT product_code FROM product
                                     WHERE product_id=COALESCE(r.product_id,r.source_id)), '')
                        THEN '产品作业规范' ELSE '产品资料' END AS sourceType,
                   CASE WHEN r.source_no <> COALESCE((SELECT product_code FROM product
                             WHERE product_id=COALESCE(r.product_id,r.source_id)), '')
                        THEN r.source_no ELSE NULL END AS sourceNo
              FROM sys_attachment_ref r
              JOIN sys_attachment a ON a.id=r.attachment_id AND a.deleted=0
              JOIN sys_attachment_type dt ON dt.type_code=r.document_type AND dt.deleted=0
             WHERE r.deleted=0 AND r.ref_state<>'draft' AND r.source_type='product'
               AND (r.product_id=? OR (r.product_id IS NULL AND r.source_id=?))
               AND dt.parent_id=(SELECT type_id FROM sys_attachment_type WHERE type_code='CUSTOMER_DOC' AND deleted=0)
             ORDER BY a.create_time DESC,r.id DESC
            """;

    public List<Map<String, Object>> list(Long productId) {
        return query(productId, false);
    }

    /** 发布事务内锁定引用和文件；用于来源令牌，解除/改名/类型变化都纳入并发校验。 */
    public List<Map<String, Object>> lockForSnapshot(Long productId) {
        return query(productId, true);
    }

    private List<Map<String, Object>> query(Long productId, boolean lock) {
        if (productId == null) return List.of();
        String suffix = lock ? " FOR SHARE" : "";
        List<Map<String, Object>> rows = new ArrayList<>(jdbc.queryForList(QUERY + suffix, productId));
        rows.addAll(jdbc.queryForList(PRODUCT_QUERY + suffix, productId, productId));
        // 同一引用只保留一行（产品级引用不会命中单据分支，这里防御未来来源交叉）；保持双查询各自的时间序。
        Map<Object, Map<String, Object>> byRef = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object refId = row.get("ref_id");
            if (refId == null) continue;
            Object bizId = row.get("biz_id");
            // 产品级引用可能只有 product_id（历史行 source_id 为空），此时按当前产品判读权限。
            long readId = bizId != null ? ((Number) bizId).longValue() : productId;
            if (!sources.canRead((String) row.get("biz_type"), readId)) continue;
            byRef.putIfAbsent(refId, row);
        }
        List<Map<String, Object>> merged = new ArrayList<>(byRef.values());
        merged.sort(Comparator
                .comparing((Map<String, Object> row) -> String.valueOf(row.get("create_time")))
                .reversed()
                .thenComparing(row -> -((Number) row.get("ref_id")).longValue()));
        return merged;
    }
}
