package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 产品菲林台账只读服务（任务码 dev-20261208-130）：按产品返回主档、当前版本、色版行与可用片/版统计。
 * 一产品一规范；无主档返回 hasArchive=false 和空行，由前端给空态，不写任何业务表。
 */
@Service
@RequiredArgsConstructor
public class FilmLedgerService {
    private final FilmLedgerQuery query;

    /** 出片申请产品规范：MISSING=当前有效色版尚未全部被可用底片覆盖（含共版）；过滤后再分页。 */
    @Transactional(readOnly = true)
    public Map<String, Object> issueSpecs(String keyword, String issueState, Integer pageNum, Integer pageSize) {
        String state = issueState == null || issueState.isBlank()
                ? "ALL" : issueState.trim().toUpperCase(java.util.Locale.ROOT);
        FilmIssueReadiness.Filter filter;
        try { filter = FilmIssueReadiness.Filter.valueOf(state); }
        catch (IllegalArgumentException error) {
            throw new BusinessException(422, "底片齐备筛选仅支持 ALL、MISSING 或旧版 UNISSUED");
        }
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 5 : Math.min(pageSize, 100);

        List<Map<String, Object>> candidates = query.issueSpecs(keyword);
        List<Long> productIds = new ArrayList<>();
        List<Long> masterIds = new ArrayList<>();
        for (Map<String, Object> candidate : candidates) {
            productIds.add(((Number) candidate.get("productId")).longValue());
            if (candidate.get("masterId") instanceof Number master) masterIds.add(master.longValue());
        }
        Map<Long, List<Long>> stylesByMaster = query.activeStyleIdsByMaster(productIds, masterIds);
        Map<Long, FilmLedgerQuery.CopyCoverage> coverageByMaster = query.copyCoverageByMaster(stylesByMaster);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> candidate : candidates) {
            boolean archived = candidate.get("masterId") instanceof Number;
            boolean hasCurrent = candidate.get("currentVersionId") instanceof Number;
            long masterId = archived ? ((Number) candidate.get("masterId")).longValue() : 0L;
            int styleCount = archived && hasCurrent
                    ? stylesByMaster.getOrDefault(masterId, List.of()).size() : 0;
            FilmLedgerQuery.CopyCoverage coverage = archived && hasCurrent
                    ? coverageByMaster.getOrDefault(masterId, FilmLedgerQuery.CopyCoverage.EMPTY)
                    : FilmLedgerQuery.CopyCoverage.EMPTY;
            int availableCopies = coverage.copyCount();
            int coveredStyles = coverage.coveredStyleCount();
            FilmIssueReadiness readiness = FilmIssueReadiness.fromCoverage(styleCount, coveredStyles);
            if (filter == FilmIssueReadiness.Filter.MISSING
                    && readiness != FilmIssueReadiness.PARTIAL && readiness != FilmIssueReadiness.NONE) continue;
            if (filter == FilmIssueReadiness.Filter.UNISSUED && availableCopies > 0) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productId", candidate.get("productId"));
            row.put("productCode", candidate.get("productCode"));
            row.put("productName", candidate.get("productName"));
            row.put("machineModel", candidate.get("machineModel"));
            row.put("hasArchive", archived);
            row.put("currentVersionId", candidate.get("currentVersionId"));
            row.put("currentVersionNo", candidate.get("currentVersionNo"));
            row.put("styleCount", styleCount);
            row.put("availableCopyCount", availableCopies);
            row.put("coveredStyleCount", coveredStyles);
            row.put("hasAvailableCopy", availableCopies > 0);
            row.put("issueState", readiness.name());
            rows.add(row);
        }
        int total = rows.size();
        long offset = (long) (page - 1) * size;
        int from = (int) Math.min(offset, total);
        int to = Math.min(from + size, total);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", rows.subList(from, to));
        result.put("total", total);
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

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
        List<Map<String, Object>> styles = new ArrayList<>();
        if (master == null) {
            // 无主档也返回游离草稿行（dev-20261217-017），由前端提示先建档。
            result.put("hasArchive", false);
            result.put("master", null);
            result.put("currentVersion", null);
            result.put("draftVersion", null);
            result.put("filmId", null);
            result.put("filmNo", null);
        } else {
            long masterId = ((Number) master.get("masterId")).longValue();
            styles.addAll(query.styles(masterId, productId));
            Map<String, Object> currentVersion = query.currentVersion(masterId);
            result.put("hasArchive", true);
            result.put("master", master);
            result.put("currentVersion", currentVersion);
            result.put("draftVersion", query.draft(masterId));
            result.put("filmId", currentVersion == null ? null : currentVersion.get("filmId"));
            result.put("filmNo", currentVersion == null ? null : currentVersion.get("filmNo"));
        }
        styles.addAll(query.orphanDraftStyles(productId));
        styles.sort(java.util.Comparator.comparing(
                style -> Objects.toString(style.get("styleNo"), ""), String.CASE_INSENSITIVE_ORDER));

        List<Long> styleIds = new ArrayList<>(styles.size());
        for (Map<String, Object> style : styles) styleIds.add(((Number) style.get("styleId")).longValue());
        Map<Long, FilmLedgerQuery.StyleCopySummary> copies = query.styleCopySummaries(styleIds);
        Map<Long, Integer> plates = query.availablePlateCounts(styleIds);
        Map<Long, FilmStyleCoPlateQuery.Group> coPlateGroups = query.coPlateGroups(styleIds);
        for (Map<String, Object> style : styles) {
            long styleId = ((Number) style.get("styleId")).longValue();
            FilmLedgerQuery.StyleCopySummary copySummary = copies.getOrDefault(styleId, FilmLedgerQuery.StyleCopySummary.EMPTY);
            style.put("availableCopyCount", copySummary.availableCopyCount());
            style.put("copySummary", copySummary);
            style.put("availablePlateCount", plates.getOrDefault(styleId, 0));
            FilmStyleCoPlateQuery.Group group = coPlateGroups.get(styleId);
            if (group != null && group.groupId() != null) {
                style.put("coPlateGroupId", group.groupId());
                style.put("coPlateLabel", group.label());
            }
        }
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
