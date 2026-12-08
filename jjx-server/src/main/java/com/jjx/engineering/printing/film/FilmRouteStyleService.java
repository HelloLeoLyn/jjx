package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工艺路线印刷行选择器（任务码 dev-20261208-151）：只列本产品 ACTIVE、未作废、至少发布过一次的色版行，
 * 并带出行级生效版本 Vn。草稿改动不影响可选性，但冻结时会单独校验。
 */
@Service
@RequiredArgsConstructor
public class FilmRouteStyleService {
    private final FilmRouteStyleQuery query;
    private final PrintChainQuery chains;
    private final ObjectMapper json;

    @Transactional(readOnly = true)
    public Map<String, Object> page(Long productId, String keyword, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        List<Map<String, Object>> records = new ArrayList<>();
        if (productId != null && productId > 0) {
            Map<String, Object> master = query.master(productId);
            if (master != null) {
                long masterId = ((Number) master.get("masterId")).longValue();
                Map<Long, Map<String, Object>> pointers = new LinkedHashMap<>();
                for (Map<String, Object> row : query.pointers(masterId))
                    pointers.put(((Number) row.get("styleId")).longValue(), row);
                Map<Long, Map<String, Object>> published = publishedRows(masterId);
                for (Map<String, Object> style : query.styles(productId, keyword)) {
                    long styleId = ((Number) style.get("styleId")).longValue();
                    Map<String, Object> version = pointers.get(styleId);
                    if (version == null) version = published.get(styleId);
                    if (version == null) continue;
                    Map<String, Object> record = new LinkedHashMap<>(style);
                    record.put("effectiveVersionId", version.get("versionId"));
                    record.put("effectiveVersionNo", version.get("versionNo"));
                    records.add(record);
                }
                attachFilms(records);
            }
        }
        int from = Math.min(records.size(), (page - 1) * size);
        int to = Math.min(records.size(), from + size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records.subList(from, to));
        result.put("total", records.size());
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    /** 路线行保留原有档案引用：主动归属档案按样式批量回填，不在主查询里 JOIN。 */
    private void attachFilms(List<Map<String, Object>> records) {
        if (records.isEmpty()) return;
        List<Long> styleIds = new ArrayList<>(records.size());
        for (Map<String, Object> record : records) styleIds.add(((Number) record.get("styleId")).longValue());
        Map<Long, Map<String, Object>> byStyle = new LinkedHashMap<>();
        for (Map<String, Object> film : chains.filmsOfStyles(styleIds)) {
            if ("DISABLED".equals(java.util.Objects.toString(film.get("filmStatus"), ""))) continue;
            byStyle.putIfAbsent(((Number) film.get("styleId")).longValue(), film);
        }
        for (Map<String, Object> record : records) {
            Map<String, Object> film = byStyle.get(((Number) record.get("styleId")).longValue());
            if (film == null) continue;
            record.put("filmId", film.get("filmId"));
            record.put("filmNo", film.get("filmNo"));
            record.put("filmName", film.get("filmName"));
            record.put("designFileId", film.get("designFileId"));
        }
    }

    /** PUBLISHED 版本快照里的样式 → 版本号；主档唯一 PUBLISHED，因此样式只会出现一次。 */
    private Map<Long, Map<String, Object>> publishedRows(long masterId) {
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> version : query.publishedVersions(masterId)) {
            String raw = version.get("contentSnapshot") == null ? null : version.get("contentSnapshot").toString();
            if (raw == null || raw.isBlank()) continue;
            try {
                JsonNode content = json.readTree(raw);
                for (JsonNode style : content.path("styles")) {
                    long styleId = style.path("styleId").asLong();
                    if (styleId <= 0) continue;
                    result.putIfAbsent(styleId, Map.of(
                            "versionId", version.get("versionId"),
                            "versionNo", version.get("versionNo")));
                }
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                // 历史快照格式异常时该版本不参与回退，选择器少一行比猜版本安全。
            }
        }
        return result;
    }
}
