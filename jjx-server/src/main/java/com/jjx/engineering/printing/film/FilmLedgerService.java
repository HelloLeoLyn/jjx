package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 产品菲林台账只读服务（任务码 dev-20261208-130）：按产品返回主档、当前版本、色版行与可用片/版统计。
 * 一产品一规范；无主档返回 hasArchive=false 和空行，由前端给空态，不写任何业务表。
 */
@Service
@RequiredArgsConstructor
public class FilmLedgerService {
    private final FilmLedgerQuery query;

    /** 已建档产品ID批量查询（任务码 dev-20261208-134）：新建菲林候选过滤用，不逐产品请求。 */
    @Transactional(readOnly = true)
    public List<Long> archivedProductIds() {
        return query.archivedProductIds();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> ledger(long productId) {
        Map<String, Object> product = query.product(productId);
        if (product == null) throw new BusinessException(404, "产品不存在");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product", product);
        Map<String, Object> master = query.master(productId);
        if (master == null) {
            result.put("hasArchive", false);
            result.put("master", null);
            result.put("currentVersion", null);
            result.put("draftVersion", null);
            result.put("filmId", null);
            result.put("filmNo", null);
            result.put("styles", List.of());
            result.put("summary", summary(0, 0, 0));
            return result;
        }

        long masterId = ((Number) master.get("masterId")).longValue();
        List<Map<String, Object>> styles = query.styles(masterId, productId);
        List<Long> styleIds = new ArrayList<>(styles.size());
        for (Map<String, Object> style : styles) styleIds.add(((Number) style.get("styleId")).longValue());
        Map<Long, Integer> copies = query.availableCopyCounts(styleIds);
        Map<Long, Integer> plates = query.availablePlateCounts(styleIds);
        for (Map<String, Object> style : styles) {
            long styleId = ((Number) style.get("styleId")).longValue();
            style.put("availableCopyCount", copies.getOrDefault(styleId, 0));
            style.put("availablePlateCount", plates.getOrDefault(styleId, 0));
        }

        Map<String, Object> currentVersion = query.currentVersion(masterId);
        result.put("hasArchive", true);
        result.put("master", master);
        result.put("currentVersion", currentVersion);
        result.put("draftVersion", query.draft(masterId));
        result.put("filmId", currentVersion == null ? null : currentVersion.get("filmId"));
        result.put("filmNo", currentVersion == null ? null : currentVersion.get("filmNo"));
        result.put("styles", styles);
        result.put("summary", summary(styles.size(), query.availableCopyTotal(styleIds),
                query.availablePlateTotal(styleIds)));
        return result;
    }

    private static Map<String, Object> summary(int styleCount, int copies, int plates) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("styleCount", styleCount);
        summary.put("availableCopyCount", copies);
        summary.put("availablePlateCount", plates);
        return summary;
    }
}
