package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 产品菲林台账读模型（任务码 dev-20261208-130）：只读，不写业务表。
 * 主档/版本/色版行按单表或聚合内三表 JOIN；可用底片、网版按样式批量 IN 统计，跨聚合在服务层组装。
 */
@Repository
@RequiredArgsConstructor
public class FilmLedgerQuery {
    private final JdbcTemplate jdbc;
    @Autowired(required = false)
    private FilmStyleCoPlateQuery coPlateQuery;

    Map<String, Object> product(long productId) {
        var rows = jdbc.queryForList("""
            SELECT product_id AS productId, product_code AS productCode, product_name AS productName
              FROM product WHERE product_id=?
            """, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 已建档产品ID（任务码 dev-20261208-134）：建主档或历史叶子档案都算，只读批量判断。 */
    List<Long> archivedProductIds() {
        return jdbc.queryForList("""
            SELECT product_id FROM film_master
            UNION
            SELECT s.product_id
              FROM style s
              JOIN film_style_rel r ON r.style_id=s.style_id
              JOIN film f ON f.film_id=r.film_id AND f.parent_film_id IS NULL
            """, Long.class);
    }

    Map<String, Object> master(long productId) {
        var rows = jdbc.queryForList("SELECT master_id AS masterId,product_id AS productId,revision"
                + " FROM film_master WHERE product_id=?", productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 当前生效版本：film_version 的 active_master_id 唯一键保证每主档至多一条 PUBLISHED。 */
    Map<String, Object> currentVersion(long masterId) {
        var rows = jdbc.queryForList("""
            SELECT version_id AS versionId, version_no AS versionNo, status,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.filmId')) AS filmId,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.filmNo')) AS filmNo,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.designFileId')) AS designFileId,
                   create_by AS createBy, create_time AS createTime,
                   published_by AS publishedBy, published_time AS publishedTime
              FROM film_version WHERE master_id=? AND status='PUBLISHED'
            """, masterId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 未发布草稿：一主档至多一份，台账头卡与“编辑中”状态用。 */
    Map<String, Object> draft(long masterId) {
        var rows = jdbc.queryForList("""
            SELECT version_id AS versionId, version_no AS versionNo, revision,
                   update_time AS updateTime,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.designFileId')) AS designFileId,
                   JSON_LENGTH(content_snapshot,'$.styles') AS styleCount
              FROM film_version WHERE master_id=? AND status='DRAFT'
             ORDER BY version_id DESC LIMIT 1
            """, masterId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 色版行 = 产品 style + 行级生效指针 + 指针版本号；三表 JOIN 均在主键/唯一键上。 */
    List<Map<String, Object>> styles(long masterId, long productId) {
        return jdbc.queryForList("""
            SELECT s.style_id AS styleId, s.style_no AS styleNo, s.name, s.color_no AS colorNo,
                   s.ink_no AS inkNo, s.print_side AS printSide, s.print_options AS printOptions, s.finish, s.mesh, s.status,
                   s.image_file_id AS imageFileId,
                   c.version_id AS effectiveVersionId, v.version_no AS effectiveVersionNo
              FROM style s
              JOIN film_style_current c ON c.style_id=s.style_id AND c.master_id=?
              JOIN film_version v ON v.version_id=c.version_id
             WHERE s.product_id=?
             ORDER BY s.style_no
            """, masterId, productId);
    }

    /**
     * 游离草稿色版行（任务码 dev-20261217-017）：本产品 status=DRAFT 且尚无 film_style_current 指针的行。
     * 路线手录印刷工序生成的草稿行不建主档/版本，台账也要能看到；无生效版本字段返回 null。
     */
    List<Map<String, Object>> orphanDraftStyles(long productId) {
        return jdbc.queryForList("""
            SELECT s.style_id AS styleId, s.style_no AS styleNo, s.name, s.color_no AS colorNo,
                   s.ink_no AS inkNo, s.print_side AS printSide, s.print_options AS printOptions, s.finish, s.mesh, s.status,
                   s.image_file_id AS imageFileId,
                   NULL AS effectiveVersionId, NULL AS effectiveVersionNo
              FROM style s
             WHERE s.product_id=? AND s.status='DRAFT'
               AND NOT EXISTS (SELECT 1 FROM film_style_current c WHERE c.style_id=s.style_id)
             ORDER BY s.style_no
            """, productId);
    }

    /** 共版组内的资源对每个成员都可查；系统只按操作员保存的关系展开，不比较图案、颜色或状态。 */
    private Map<Long, Set<Long>> styleGroups(List<Long> styleIds) {
        Map<Long, Set<Long>> groups = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return groups;
        if (coPlateQuery == null) {
            for (Long id : styleIds) if (id != null) groups.put(id, new LinkedHashSet<>(Set.of(id)));
            return groups;
        }
        Map<Long, Set<Long>> queried = coPlateQuery.members(styleIds);
        for (Long id : styleIds) {
            if (id == null) continue;
            groups.put(id, queried.getOrDefault(id, new LinkedHashSet<>(Set.of(id))));
        }
        return groups;
    }

    private Set<Long> expandedGroups(List<Long> styleIds) {
        Set<Long> result = new LinkedHashSet<>();
        for (Set<Long> members : styleGroups(styleIds).values()) result.addAll(members);
        return result;
    }

    enum CopyAvailability { DIRECT, SHARED, MISSING }
    record StyleCopySummary(int availableCopyCount, int directCopyCount, int sharedCopyCount,
                            int pendingIssueCount, int pendingReceiveCount, CopyAvailability availability) {
        static final StyleCopySummary EMPTY = new StyleCopySummary(0,0,0,0,0,CopyAvailability.MISSING);
    }

    /** 底片情况读模型：按色版索引批量读取聚合内两表，待出片/待回片与可用片分别去重。 */
    Map<Long, StyleCopySummary> styleCopySummaries(List<Long> styleIds) {
        Map<Long, StyleCopySummary> result = new LinkedHashMap<>();
        if (styleIds == null || styleIds.isEmpty()) return result;
        Map<Long, Set<Long>> groups = styleGroups(styleIds);
        Set<Long> expanded = new LinkedHashSet<>();
        groups.values().forEach(expanded::addAll);
        Map<String, Map<Long, Set<Long>>> byStatus = new LinkedHashMap<>();
        String available = FilmLifecycleEnums.CopyStatus.AVAILABLE.name();
        String requested = FilmLifecycleEnums.CopyStatus.REQUESTED.name();
        String issued = FilmLifecycleEnums.CopyStatus.ISSUED.name();
        if (!expanded.isEmpty()) {
            List<Object> args = new ArrayList<>(expanded);
            args.addAll(List.of(available, requested, issued));
            for (var row : jdbc.queryForList("""
                    SELECT cs.style_id AS styleId,c.copy_id AS copyId,c.status AS copyStatus
                      FROM film_copy_style cs JOIN film_copy c ON c.copy_id=cs.copy_id
                     WHERE cs.style_id IN (""" + FilmQuery.marks(expanded.size()) + ") AND c.status IN (?,?,?)", args.toArray())) {
                byStatus.computeIfAbsent(row.get("copyStatus").toString(), key -> new LinkedHashMap<>())
                        .computeIfAbsent(((Number)row.get("styleId")).longValue(), key -> new LinkedHashSet<>())
                        .add(((Number)row.get("copyId")).longValue());
            }
        }
        var availableByStyle = byStatus.getOrDefault(available, Map.of());
        for (var entry : groups.entrySet()) {
            Set<Long> allAvailable = groupCopies(availableByStyle, entry.getValue());
            Set<Long> direct = availableByStyle.getOrDefault(entry.getKey(), Set.of());
            Set<Long> shared = new LinkedHashSet<>(allAvailable);
            shared.removeAll(direct); // 同一张片覆盖本行及同组其他行，只计为本行可用，不重复加共享数。
            CopyAvailability state = !direct.isEmpty() ? CopyAvailability.DIRECT
                    : !shared.isEmpty() ? CopyAvailability.SHARED : CopyAvailability.MISSING;
            result.put(entry.getKey(), new StyleCopySummary(allAvailable.size(),direct.size(),shared.size(),
                    groupCopies(byStatus.getOrDefault(requested,Map.of()),entry.getValue()).size(),
                    groupCopies(byStatus.getOrDefault(issued,Map.of()),entry.getValue()).size(),state));
        }
        return result;
    }

    private static Set<Long> groupCopies(Map<Long, Set<Long>> byStyle, Set<Long> group) {
        Set<Long> copies = new LinkedHashSet<>();
        for (Long member : group) copies.addAll(byStyle.getOrDefault(member, Set.of()));
        return copies;
    }

    /** 沿用 AVAILABLE 可用口径；详情及台账数量复用同一逐色版读模型。 */
    Map<Long, Integer> availableCopyCounts(List<Long> styleIds) {
        Map<Long, Integer> result = new LinkedHashMap<>();
        styleCopySummaries(styleIds).forEach((id, summary) -> result.put(id, summary.availableCopyCount()));
        return result;
    }

    /** 可用网版：sources_json 覆盖该样式（或同组样式）且 status=RELEASED 的网版，单表 JSON_TABLE 批量统计。 */
    Map<Long, Integer> availablePlateCounts(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return Map.of();
        Map<Long, Set<Long>> groups = styleGroups(styleIds);
        Set<Long> expanded = expandedGroups(styleIds);
        Map<Long, Set<Long>> platesByStyle = new LinkedHashMap<>();
        if (!expanded.isEmpty()) {
            var rows = jdbc.queryForList("""
                SELECT jt.style_id AS styleId, p.plate_id AS plateId
                  FROM engineering_screen_plate p
                  CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                       NESTED PATH '$.styles[*]' COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
                 WHERE p.status='RELEASED' AND p.sources_json IS NOT NULL
                   AND jt.style_id IN (""" + FilmQuery.marks(expanded.size()) + ")",
                    expanded.toArray());
            for (var row : rows) {
                platesByStyle.computeIfAbsent(((Number) row.get("styleId")).longValue(), key -> new LinkedHashSet<>())
                        .add(((Number) row.get("plateId")).longValue());
            }
        }
        Map<Long, Integer> result = new LinkedHashMap<>();
        for (Long styleId : styleIds) {
            if (styleId == null) continue;
            Set<Long> plates = new LinkedHashSet<>();
            for (Long member : groups.getOrDefault(styleId, Set.of(styleId)))
                plates.addAll(platesByStyle.getOrDefault(member, Set.of()));
            result.put(styleId, plates.size());
        }
        return result;
    }

    /** 产品级可用底片去重总数；不能把逐行数直接相加，否则跨行共用的片会重复。 */
    int availableCopyTotal(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return 0;
        Set<Long> expanded = expandedGroups(styleIds);
        if (expanded.isEmpty()) return 0;
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT c.copy_id) FROM film_copy_style cs
              JOIN film_copy c ON c.copy_id=cs.copy_id
             WHERE cs.style_id IN (""" + FilmQuery.marks(expanded.size()) + ") AND c.status='AVAILABLE'",
                Integer.class, expanded.toArray());
        return count == null ? 0 : count;
    }

    /** 产品级可用网版去重总数。 */
    int availablePlateTotal(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return 0;
        Set<Long> expanded = expandedGroups(styleIds);
        if (expanded.isEmpty()) return 0;
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT p.plate_id)
              FROM engineering_screen_plate p
              CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                   NESTED PATH '$.styles[*]' COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
             WHERE p.status='RELEASED' AND p.sources_json IS NOT NULL
               AND jt.style_id IN (""" + FilmQuery.marks(expanded.size()) + ")",
                Integer.class, expanded.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 出片申请产品菲林规范候选（任务码 dev-20261222-013，读模型展示）：产品按编码/机种号过滤后，
     * 左连唯一主档与当前 PUBLISHED 版本（主档 product_id 唯一键、版本 active_master_id 唯一键），
     * 无规范的产品也返回 hasArchive=false，由服务层组装统计与分页。
     */
    List<Map<String, Object>> issueSpecs(String keyword) {
        StringBuilder sql = new StringBuilder("""
            SELECT p.product_id AS productId, p.product_code AS productCode, p.product_name AS productName,
                   p.machine_model AS machineModel, m.master_id AS masterId,
                   v.version_id AS currentVersionId, v.version_no AS currentVersionNo
              FROM product p
              LEFT JOIN film_master m ON m.product_id = p.product_id
              LEFT JOIN film_version v ON v.master_id = m.master_id AND v.status='PUBLISHED'
             WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (p.product_code LIKE ? OR p.machine_model LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY p.product_code, p.product_id");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 当前生效规范的有效色版（读模型展示）：style 按产品索引与状态过滤，主键关联生效指针；
     * 仅 ACTIVE 且存在生效指针的色版计入当前规范。返回 masterId → styleId 列表。
     */
    Map<Long, List<Long>> activeStyleIdsByMaster(Collection<Long> productIds, Collection<Long> masterIds) {
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        if (productIds == null || productIds.isEmpty() || masterIds == null || masterIds.isEmpty()) return result;
        Set<Long> candidates = new LinkedHashSet<>(masterIds);
        List<Object> args = new ArrayList<>(productIds);
        args.add(FilmEngineeringQuery.STYLE_ACTIVE);
        for (Map<String, Object> row : jdbc.queryForList("""
            SELECT s.style_id AS styleId, c.master_id AS masterId
              FROM style s
              JOIN film_style_current c ON c.style_id = s.style_id
             WHERE s.product_id IN (""" + FilmQuery.marks(productIds.size()) + ") AND s.status=?"
                + " ORDER BY s.style_no, s.style_id", args.toArray())) {
            long masterId = ((Number) row.get("masterId")).longValue();
            if (!candidates.contains(masterId)) continue;
            result.computeIfAbsent(masterId, key -> new ArrayList<>())
                    .add(((Number) row.get("styleId")).longValue());
        }
        return result;
    }

    /**
     * 出片申请读模型：每个主档的实体底片去重张数和已覆盖的有效色版数分别统计。
     * 底片聚合内两表按 idx_film_copy_style_style/film_copy 主键读取，同共版组展开后内存组装。
     * 不改变底片/网版来源，只读 film_copy_style + film_copy。
     */
    record CopyCoverage(int copyCount, int coveredStyleCount) {
        static final CopyCoverage EMPTY = new CopyCoverage(0, 0);
    }

    Map<Long, CopyCoverage> copyCoverageByMaster(Map<Long, List<Long>> styleIdsByMaster) {
        Map<Long, CopyCoverage> result = new LinkedHashMap<>();
        if (styleIdsByMaster == null || styleIdsByMaster.isEmpty()) return result;
        List<Long> allStyles = new ArrayList<>();
        for (List<Long> ids : styleIdsByMaster.values())
            for (Long id : ids) if (id != null) allStyles.add(id);
        Map<Long, Set<Long>> groups = styleGroups(allStyles);
        Set<Long> expanded = expandedGroups(allStyles);
        Map<Long, Set<Long>> copiesByStyle = new LinkedHashMap<>();
        if (!expanded.isEmpty()) {
            for (Map<String, Object> row : jdbc.queryForList("""
                SELECT cs.style_id AS styleId, c.copy_id AS copyId
                  FROM film_copy_style cs
                  JOIN film_copy c ON c.copy_id = cs.copy_id
                 WHERE cs.style_id IN (""" + FilmQuery.marks(expanded.size()) + ") AND c.status='AVAILABLE'",
                    expanded.toArray())) {
                copiesByStyle.computeIfAbsent(((Number) row.get("styleId")).longValue(),
                        key -> new LinkedHashSet<>())
                        .add(((Number) row.get("copyId")).longValue());
            }
        }
        for (Map.Entry<Long, List<Long>> entry : styleIdsByMaster.entrySet()) {
            Set<Long> copies = new LinkedHashSet<>();
            int coveredStyles = 0;
            for (Long styleId : new LinkedHashSet<>(entry.getValue())) {
                boolean covered = false;
                for (Long member : groups.getOrDefault(styleId, Set.of(styleId))) {
                    Set<Long> memberCopies = copiesByStyle.getOrDefault(member, Set.of());
                    covered |= !memberCopies.isEmpty();
                    copies.addAll(memberCopies);
                }
                if (covered) coveredStyles++;
            }
            result.put(entry.getKey(), new CopyCoverage(copies.size(), coveredStyles));
        }
        return result;
    }

    /** 色版行共版展示信息：只读 style.co_plate_group_id，未设置返回空；不参与出片校验。 */
    Map<Long, FilmStyleCoPlateQuery.Group> coPlateGroups(Collection<Long> styleIds) {
        if (coPlateQuery == null || styleIds == null || styleIds.isEmpty()) return Map.of();
        return coPlateQuery.groups(styleIds);
    }

    String productMachineModel(long productId) {
        var rows = jdbc.queryForList("SELECT machine_model AS machineModel FROM product WHERE product_id=?", productId);
        return rows.isEmpty() ? null : Objects.toString(rows.getFirst().get("machineModel"), null);
    }

}
