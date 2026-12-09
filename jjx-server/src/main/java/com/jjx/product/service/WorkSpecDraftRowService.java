package com.jjx.product.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 作业规范草稿行（任务 dev-20261210-003）：草稿与定版同构，
 * 存 product_work_spec_version(status=DRAFT) + SPEC_JSON 条目，不再另存 product.work_spec_json。
 * 升级=复制源版本条目生成 DRAFT 行；放弃=删 DRAFT 行；发布后不保留草稿。
 */
@Service
@RequiredArgsConstructor
public class WorkSpecDraftRowService {
    private final JdbcTemplate jdbc;

    /** 当前编辑中的行（DRAFT/PENDING）；没有则 null。 */
    public Long activeRowId(Long productId) {
        List<Long> rows = jdbc.queryForList(
                "SELECT id FROM product_work_spec_version WHERE product_id=? AND status IN ('DRAFT','PENDING') AND deleted=0 ORDER BY id DESC LIMIT 1",
                Long.class, productId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Long draftRowId(Long productId) {
        List<Long> rows = jdbc.queryForList(
                "SELECT id FROM product_work_spec_version WHERE product_id=? AND status='DRAFT' AND deleted=0 ORDER BY id DESC LIMIT 1",
                Long.class, productId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public boolean hasPublished(Long productId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_work_spec_version WHERE product_id=? AND status='PUBLISHED' AND deleted=0",
                Integer.class, productId);
        return count != null && count > 0;
    }

    /** 建草稿行并返回行 ID；baseVersionId 非空时复制该版本条目（升级），否则只建一份空正文。 */
    public Long ensureDraft(Long productId, Long baseVersionId, String operator) {
        Long existing = activeRowId(productId);
        if (existing != null) return existing;
        Integer seq = jdbc.queryForObject(
                "SELECT COUNT(*)+1 FROM product_work_spec_version WHERE product_id=? AND deleted=0 AND status<>'DRAFT'",
                Integer.class, productId);
        int number = seq == null ? 1 : seq;
        jdbc.update("INSERT INTO product_work_spec_version (product_id,version_no,status,based_on_version_id,create_by,create_time) "
                + "VALUES (?,?,'DRAFT',?,?,NOW())", productId, "V" + number + ".0", baseVersionId, operator);
        Long rowId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (baseVersionId != null) {
            jdbc.update("INSERT INTO product_work_spec_item (spec_version_id,resource_type,source_id,source_version_id,film_id,"
                    + "film_style_json,operation_ref,snapshot_json,content_hash,sort_order,create_by,create_time) "
                    + "SELECT ?,resource_type,source_id,source_version_id,film_id,film_style_json,operation_ref,snapshot_json,"
                    + "content_hash,sort_order,?,NOW() FROM product_work_spec_item WHERE spec_version_id=?",
                    rowId, operator, baseVersionId);
        }
        Integer items = jdbc.queryForObject(
                "SELECT COUNT(*) FROM product_work_spec_item WHERE spec_version_id=? AND resource_type='SPEC_JSON'",
                Integer.class, rowId);
        if (items == null || items == 0) {
            jdbc.update("INSERT INTO product_work_spec_item (spec_version_id,resource_type,snapshot_json,sort_order,create_by,create_time) "
                    + "VALUES (?, 'SPEC_JSON', '{}', 0, ?, NOW())", rowId, operator);
        }
        return rowId;
    }

    /** 放弃草稿：只删 DRAFT 行及其条目，不动已发布版本。 */
    public void discardDraft(Long productId) {
        Long rowId = draftRowId(productId);
        if (rowId == null) return;
        jdbc.update("DELETE FROM product_work_spec_item WHERE spec_version_id=?", rowId);
        jdbc.update("DELETE FROM product_work_spec_version WHERE id=? AND status='DRAFT'", rowId);
    }

    /** 最新已发布版本的正文快照，供“无草稿/待审核”时只读展示。 */
    public Map<String, Object> latestPublished(Long productId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT v.id AS versionId, v.version_no AS versionNo, CAST(i.snapshot_json AS CHAR) AS specJson "
                        + "FROM product_work_spec_version v "
                        + "JOIN product_work_spec_item i ON i.spec_version_id=v.id AND i.resource_type='SPEC_JSON' "
                        + "WHERE v.product_id=? AND v.status='PUBLISHED' AND v.deleted=0 "
                        + "ORDER BY v.published_at DESC, v.id DESC LIMIT 1",
                productId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
