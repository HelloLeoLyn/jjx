package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 色版库挑选只读服务（任务码 dev-20261209-011）：跨产品按关键字分页返回色版行主数据、来源产品与真实状态，
 * 并给出该行在来源产品里是否已有未定版草稿改动（有 = 变更中，无 = 已生效）。
 * 一产品一主档；草稿改动按 film_version 快照与已发布快照逐行比对，与定版发布的判定同一实现
 * （FilmVersionSnapshot.sameStyle），不在本服务另造一套比对口径。
 */
@Service
@RequiredArgsConstructor
public class FilmStyleLibraryService {
    private final FilmStyleLibraryQuery query;
    private final FilmVersionSnapshot snapshots;

    /** productId 可选：按机种（来源产品）过滤，同时作用于总数与分页结果；为空时保持跨产品查询。 */
    @Transactional(readOnly = true)
    public Map<String, Object> page(String keyword, Long productId, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        Long productFilter = productId != null && productId > 0 ? productId : null;
        List<Long> productIds = keyword == null || keyword.isBlank()
                ? List.of() : query.productIdsByKeyword(keyword.trim());
        long total = query.styleCount(keyword, productFilter, productIds);
        List<Map<String, Object>> records = query.styles(keyword, productFilter, productIds, size, (page - 1) * size);
        attachSource(records);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total);
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    /** 来源产品与草稿状态：批量 IN 组装，逐条只做内存查表。 */
    private void attachSource(List<Map<String, Object>> records) {
        if (records.isEmpty()) return;
        List<Long> productIds = new ArrayList<>(new LinkedHashSet<>(
                records.stream().map(row -> number(row.get("productId"))).filter(id -> id > 0).toList()));
        Map<Long, Map<String, Object>> products = new LinkedHashMap<>();
        for (Map<String, Object> product : query.productsByIds(productIds))
            products.put(number(product.get("productId")), product);
        Map<Long, Long> masters = new LinkedHashMap<>();
        for (Map<String, Object> master : query.mastersByProductIds(productIds))
            masters.put(number(master.get("productId")), number(master.get("masterId")));
        Map<Long, Map<String, Object>> versions = new LinkedHashMap<>();
        for (Map<String, Object> version : query.versions(new ArrayList<>(new LinkedHashSet<>(masters.values()))))
            versions.put(number(version.get("versionId")), version);
        Map<Long, Snapshots> snapshotsByMaster = snapshotsByMaster(masters, versions);

        for (Map<String, Object> record : records) {
            long productId = number(record.get("productId"));
            Map<String, Object> product = products.get(productId);
            record.put("productCode", product == null ? null : product.get("productCode"));
            record.put("productName", product == null ? null : product.get("productName"));
            Snapshots source = snapshotsByMaster.get(masters.getOrDefault(productId, 0L));
            record.put("draftChanged", source != null
                    && changed(source, number(record.get("styleId"))));
        }
    }

    /** 每个主档的草稿/已发布快照只解析一次；历史快照格式异常时该产品不参与变更判定。 */
    private Map<Long, Snapshots> snapshotsByMaster(Map<Long, Long> masters, Map<Long, Map<String, Object>> versions) {
        Map<Long, Snapshots> result = new LinkedHashMap<>();
        for (long masterId : masters.values()) {
            ObjectNode draft = null;
            ObjectNode published = null;
            for (Map<String, Object> version : versions.values()) {
                if (number(version.get("masterId")) != masterId) continue;
                ObjectNode content = content(version.get("contentSnapshot"));
                if (content == null) continue;
                if (FilmEngineeringQuery.STYLE_DRAFT.equals(toString(version.get("status")))) draft = content;
                else published = content;
            }
            if (draft != null) result.put(masterId, new Snapshots(draft, published));
        }
        return result;
    }

    /** 草稿里没有该行 = 在草稿中被作废（待定版）；有该行则比内容，新建行与改过的行都算变更。 */
    private boolean changed(Snapshots source, long styleId) {
        Map<Long, JsonNode> draftRows = snapshots.stylesById(source.draft());
        Map<Long, JsonNode> publishedRows = source.published() == null
                ? Map.of() : snapshots.stylesById(source.published());
        JsonNode draftRow = draftRows.get(styleId);
        JsonNode publishedRow = publishedRows.get(styleId);
        if (draftRow == null) return publishedRow != null;
        return !snapshots.sameStyle(publishedRow, draftRow);
    }

    private ObjectNode content(Object raw) {
        if (raw == null || raw.toString().isBlank()) return null;
        try {
            return snapshots.parse(raw.toString());
        } catch (RuntimeException ignored) {
            // 历史快照无法解析时按「无草稿改动」展示，选择器少一次标记比整页失败安全。
            return null;
        }
    }

    private static String toString(Object value) {
        return value == null ? null : value.toString();
    }

    private static long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private record Snapshots(ObjectNode draft, ObjectNode published) {}
}
