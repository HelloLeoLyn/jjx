package com.jjx.engineering.printing.artwork;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * 菲林拼版（print_film）与菲林片拆分（print_film_copy.parent_film_id + print_film_copy_pattern）。
 * 规则（任务码 dev-20261201-005，编辑与拆片收紧 dev-20261201-021）：
 * 1）一个菲林号含多个图案；图案必须已存在于 print_artwork。
 * 2）实体片通过 print_film_id 归属菲林号；拆出的子片通过 parent_film_id 指向母片。
 * 3）拆片时子片图案必须取自母片图案，且同一图案只能拆给一张子片；母片必须留下至少一个图案。
 * 4）母片拆出子片后状态置 REMAINING（剩余可用），未拆出的图案仍记在母片的 print_film_copy_pattern。
 * 5）查询按单表 + 批量 IN 组装，不做跨表大聚合。
 * 6）编辑只改名称/备注/图案集合；已被实物片覆盖的图案不允许删除，图案增减必须同步 print_film_pattern。
 */
@Service
@RequiredArgsConstructor
public class FilmLayoutService {
    static final String FILM_DRAFT = "DRAFT";
    /** 出片申请成功后 print_film.status 落到这个值（dev-20261201-021），停在 FilmRequestService.apply 里写。 */
    static final String FILM_ISSUED = "ISSUED";
    static final String FILM_DISABLED = "DISABLED";
    static final String COPY_AVAILABLE = "AVAILABLE";
    static final String COPY_REMAINING = "REMAINING";

    private final JdbcTemplate jdbc;
    private final RedisSequenceService numbers;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final FilmLayoutQuery query;

    /** 迁移 408 是否已部署；未部署时给明确指引而不是 500。 */
    static boolean schemaReady(JdbcTemplate jdbc) {
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
            AND ((TABLE_NAME='print_film' AND COLUMN_NAME='film_no')
              OR (TABLE_NAME='print_film_pattern' AND COLUMN_NAME='artwork_id')
              OR (TABLE_NAME='print_film_copy' AND COLUMN_NAME='print_film_id')
              OR (TABLE_NAME='print_film_copy_pattern' AND COLUMN_NAME='copy_id'))
            """, Integer.class);
        return count != null && count == 4;
    }

    private void requireSchema() {
        if (!schemaReady(jdbc)) throw new BusinessException(409, "菲林拼版结构尚未部署，请先完成迁移408");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }

    private String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private Map<String, Object> one(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty()) throw new BusinessException(404, "菲林号或菲林片不存在");
        return rows.getFirst();
    }

    private static long idOf(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (!(value instanceof Number number)) throw new BusinessException(500, "菲林数据结构异常：" + key);
        return number.longValue();
    }

    /** 拼版列表：主档单表查询，图案数与已出片数用批量 IN 汇总后内存组装。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String keyword, String status) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        return list(keyword, status, null);
    }

    /** 拼版列表；artworkId 非空时只列包含该图案的菲林号（出片申请选菲林号用）。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String keyword, String status, Long artworkId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        if (status != null && !status.isBlank())
            check(Set.of(FILM_DRAFT, FILM_ISSUED, FILM_DISABLED).contains(status), "菲林号状态无效");
        List<Long> restrict = artworkId == null ? null : query.filmIdsForArtwork(artworkId);
        List<Map<String, Object>> rows = query.films(keyword, status, restrict);
        if (rows.isEmpty()) return List.of();
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(idOf(row, "filmId"));
        Map<Long, Long> patternCounts = query.patternCounts(ids);
        Map<Long, Integer> issued = query.copyCounts(ids);
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            long filmId = idOf(row, "filmId");
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("patternCount", patternCounts.getOrDefault(filmId, 0L));
            item.put("issuedCount", issued.getOrDefault(filmId, 0));
            result.add(item);
        }
        return result;
    }

    /** 实体片覆盖的图案（出片后的子片/拼版片展示用）。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> copyPatterns(long filmId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        List<Long> artworkIds = query.artworkIdsOfCopy(filmId);
        Map<Long, Map<String, Object>> artworkRows = query.artworks(artworkIds);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Long artworkId : artworkIds) {
            Map<String, Object> artwork = artworkRows.get(artworkId);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("artworkId", artworkId);
            item.put("artworkNo", artwork == null ? null : artwork.get("artworkNo"));
            item.put("artworkName", artwork == null ? null : artwork.get("artworkName"));
            result.add(item);
        }
        return result;
    }

    /** 拼版详情：主档 + 图案 + 实物片，三段单表查询。 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(long filmId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        Map<String, Object> film = one("""
            SELECT film_id AS filmId, film_no AS filmNo, name, status, remark, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime, update_by AS updateBy, update_time AS updateTime
            FROM print_film WHERE film_id=?
            """, filmId);
        List<Map<String, Object>> patternRows = query.patternsOfFilm(filmId);
        List<Long> patternArtworkIds = new ArrayList<>();
        for (Map<String, Object> row : patternRows) patternArtworkIds.add(idOf(row, "artworkId"));
        Map<Long, Map<String, Object>> artworkRows = query.artworks(patternArtworkIds);
        List<Map<String, Object>> patterns = new ArrayList<>(patternRows.size());
        for (Map<String, Object> row : patternRows) {
            long artworkId = idOf(row, "artworkId");
            Map<String, Object> artwork = artworkRows.get(artworkId);
            if (artwork == null) continue;
            Map<String, Object> pattern = new LinkedHashMap<>();
            pattern.put("artworkId", artworkId);
            pattern.put("artworkNo", artwork.get("artworkNo"));
            pattern.put("artworkName", artwork.get("artworkName"));
            pattern.put("sortNo", row.get("sortNo"));
            patterns.add(pattern);
        }
        List<Map<String, Object>> copies = jdbc.queryForList("""
            SELECT film_id AS filmId, film_no AS filmNo, status, location, size, material, thickness_mm AS thicknessMm,
                   parent_film_id AS parentFilmId, lock_version AS revision
            FROM print_film_copy WHERE print_film_id=? ORDER BY film_id
            """, filmId);
        // 已出片数只数母片：拆出的子片不是新出片（dev-20261201-021）。
        int issuedCount = 0;
        for (Map<String, Object> copy : copies) if (copy.get("parentFilmId") == null) issuedCount++;
        Map<String, Object> result = new LinkedHashMap<>(film);
        result.put("patterns", patterns);
        result.put("copies", copies);
        result.put("patternCount", patterns.size());
        result.put("issuedCount", issuedCount);
        return result;
    }

    /** 新建菲林号：编号由序号服务生成，图案一次写入，重复编号按 409 返回。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> create(FilmLayoutCommands.CreateFilm command) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        String user = requireUser();
        List<Long> artworkIds = normalizedArtworkIds(command == null ? null : command.artworkIds(), "新建菲林号至少包含一个图案");
        requireArtworks(artworkIds);
        String name = optionalText(command.name(), 200, "拼版名称");
        String remark = optionalText(command.remark(), 500, "备注");
        String filmNo;
        try {
            filmNo = numbers.generateBusinessNumberByType("PRINT_FILM", "PF-", "yyMM'-'", 3);
        } catch (RuntimeException error) {
            throw new BusinessException(500, "菲林号生成失败，请稍后重试");
        }
        try {
            jdbc.update("""
                INSERT INTO print_film(film_no,name,status,remark,create_by,create_time)
                VALUES(?,?,?,?,?,NOW(3))
                """, filmNo, name, FILM_DRAFT, remark, user);
        } catch (DuplicateKeyException error) {
            throw new BusinessException(409, "菲林号已存在，请重试");
        }
        long filmId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        int sort = 0;
        for (long artworkId : artworkIds)
            jdbc.update("""
                INSERT INTO print_film_pattern(film_id,artwork_id,sort_no,create_by,create_time)
                VALUES(?,?,?,?,NOW(3))
                """, filmId, artworkId, sort++, user);
        audit("FILM", filmId, "createFilm", null, FILM_DRAFT, user,
                "新建菲林号 " + filmNo + "，含图案 " + artworkIds.size() + " 个",
                Map.of("filmNo", filmNo, "artworkIds", artworkIds));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("filmNo", filmNo);
        result.put("status", FILM_DRAFT);
        result.put("revision", 0);
        result.put("patternCount", artworkIds.size());
        return result;
    }

    /**
     * 编辑拼版（dev-20261201-021）：改名称/备注/图案集合。
     * expectedRevision 比对 print_film.lock_version；图案增减必须同步 print_film_pattern，
     * 已被实物片（含拆出的子片）覆盖的图案不允许删除，命中即指出是哪张片。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> update(long filmId, FilmLayoutCommands.Update command) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        String user = requireUser();
        check(command != null, "缺少编辑内容");
        Map<String, Object> film = one("SELECT film_id,film_no,status,lock_version FROM print_film WHERE film_id=? FOR UPDATE",
                filmId);
        int revision = ((Number) film.get("lock_version")).intValue();
        if (command.expectedRevision() != revision)
            throw new BusinessException(409, "菲林号已变化，请刷新后重试");
        List<Long> artworkIds = normalizedArtworkIds(command.artworkIds(), "拼版至少保留一个图案");
        requireArtworks(artworkIds);
        String name = optionalText(command.name(), 200, "拼版名称");
        String remark = optionalText(command.remark(), 500, "备注");

        Set<Long> before = new LinkedHashSet<>();
        for (Map<String, Object> row : query.patternsOfFilm(filmId)) before.add(idOf(row, "artworkId"));
        Set<Long> after = new LinkedHashSet<>(artworkIds);
        List<Long> removed = new ArrayList<>();
        for (long artworkId : before) if (!after.contains(artworkId)) removed.add(artworkId);
        List<Long> added = new ArrayList<>();
        for (long artworkId : after) if (!before.contains(artworkId)) added.add(artworkId);
        if (!removed.isEmpty()) requireNoPhysicalCoverage(filmId, removed);

        jdbc.update("""
            UPDATE print_film SET name=?,remark=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3)
            WHERE film_id=?
            """, name, remark, user, filmId);
        if (!removed.isEmpty()) {
            List<Object> args = new ArrayList<>();
            args.add(filmId);
            args.addAll(removed);
            jdbc.update("DELETE FROM print_film_pattern WHERE film_id=? AND artwork_id IN (" + marks(removed.size()) + ")",
                    args.toArray());
        }
        Integer maxSort = jdbc.queryForObject("SELECT COALESCE(MAX(sort_no),-1) FROM print_film_pattern WHERE film_id=?",
                Integer.class, filmId);
        int sort = maxSort == null ? 0 : maxSort + 1;
        for (long artworkId : added)
            jdbc.update("""
                INSERT INTO print_film_pattern(film_id,artwork_id,sort_no,create_by,create_time)
                VALUES(?,?,?,?,NOW(3))
                """, filmId, artworkId, sort++, user);

        String status = Objects.toString(film.get("status"), null);
        audit("FILM", filmId, "updateFilm", status, status, user,
                "编辑菲林号 " + film.get("film_no") + "：图案 " + before.size() + "→" + after.size()
                        + (added.isEmpty() ? "" : "，新增 " + added.size() + " 个")
                        + (removed.isEmpty() ? "" : "，移除 " + removed.size() + " 个"),
                Map.of("filmNo", film.get("film_no"), "artworkIds", artworkIds, "added", added, "removed", removed));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("filmNo", film.get("film_no"));
        result.put("name", name);
        result.put("remark", remark);
        result.put("status", status);
        result.put("revision", revision + 1);
        result.put("patternCount", artworkIds.size());
        result.put("addedPatterns", added);
        result.put("removedPatterns", removed);
        return result;
    }

    /** 已被实物片覆盖的图案不允许从拼版删除：命中就报出是哪张片盖了哪个图案。 */
    private void requireNoPhysicalCoverage(long filmId, List<Long> artworkIds) {
        List<Long> copyIds = query.copyIdsOfFilm(filmId);
        if (copyIds.isEmpty()) return;
        List<Map<String, Object>> hits = query.copyPatternHits(copyIds, artworkIds);
        if (hits.isEmpty()) return;
        Set<Long> hitCopies = new LinkedHashSet<>();
        List<Long> hitArtworks = new ArrayList<>();
        for (Map<String, Object> hit : hits) {
            hitCopies.add(idOf(hit, "copyId"));
            long artworkId = idOf(hit, "artworkId");
            if (!hitArtworks.contains(artworkId)) hitArtworks.add(artworkId);
        }
        Map<Long, String> copyNos = query.copyNos(hitCopies);
        Map<Long, Map<String, Object>> artworkRows = query.artworks(hitArtworks);
        StringBuilder message = new StringBuilder("以下图案已被实物片覆盖，不能从拼版删除：");
        for (int index = 0; index < hitArtworks.size(); index++) {
            long artworkId = hitArtworks.get(index);
            List<String> nos = new ArrayList<>();
            for (Map<String, Object> hit : hits)
                if (idOf(hit, "artworkId") == artworkId) {
                    String no = copyNos.get(idOf(hit, "copyId"));
                    if (no != null) nos.add(no);
                }
            if (index > 0) message.append("；");
            message.append(patternLabel(artworkId, artworkRows)).append(" 已被 ").append(String.join("、", nos)).append(" 覆盖");
        }
        throw new BusinessException(422, message.toString());
    }

    private static String patternLabel(long artworkId, Map<Long, Map<String, Object>> artworkRows) {
        Map<String, Object> artwork = artworkRows.get(artworkId);
        Object no = artwork == null ? null : artwork.get("artworkNo");
        return no == null ? "图案#" + artworkId : "图案 " + no;
    }

    /**
     * 拆片：母片必须是可用或剩余可用；子片图案 ⊆ 母片图案、子片之间不重复；
     * 拆完母片必须留下至少一个图案（不允许拆空），拆完置 REMAINING 并把未拆出的图案留在覆盖集合里。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> split(long parentFilmId, FilmLayoutCommands.Split command) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        String user = requireUser();
        Map<String, Object> parent = one("SELECT * FROM print_film_copy WHERE film_id=? FOR UPDATE", parentFilmId);
        String parentStatus = Objects.toString(parent.get("status"), "");
        check(Set.of(COPY_AVAILABLE, COPY_REMAINING).contains(parentStatus), "只有可用或剩余可用的菲林片可以拆分");
        int revision = ((Number) parent.get("lock_version")).intValue();
        check(command != null && command.expectedRevision() == revision, "菲林片已变化，请重新加载后再拆");

        Set<Long> parentPatterns = effectivePatterns(parent);
        check(!parentPatterns.isEmpty(), "母片没有可拆的图案");

        List<FilmLayoutCommands.Child> children = command.children();
        check(children != null && !children.isEmpty() && children.size() <= 50, "一次拆分 1 至 50 张子片");
        Set<Long> assigned = new LinkedHashSet<>();
        List<List<Long>> childPatterns = new ArrayList<>();
        for (FilmLayoutCommands.Child child : children) {
            List<Long> ids = normalizedArtworkIds(child == null ? null : child.artworkIds(), "每张子片至少选择一个图案");
            for (long artworkId : ids) {
                check(parentPatterns.contains(artworkId), "子片图案必须属于母片图案");
                check(assigned.add(artworkId), "同一图案不能拆到多张子片");
            }
            requireArtworks(ids);
            childPatterns.add(ids);
        }
        // 拆空母片会留下「剩余可用但没有图案」的片（dev-20261201-021）：直接拒绝，不新增状态值。
        Set<Long> remainingPatterns = new LinkedHashSet<>(parentPatterns);
        remainingPatterns.removeAll(assigned);
        check(!remainingPatterns.isEmpty(), "拆片后母片没有剩余图案，不能拆空：请至少保留一个图案在母片");

        List<Long> created = new ArrayList<>();
        for (int index = 0; index < children.size(); index++) {
            FilmLayoutCommands.Child child = children.get(index);
            String filmNo = child.filmNo() == null || child.filmNo().isBlank() ? nextCopyNumber() : child.filmNo().trim();
            check(filmNo.length() <= 64, "子片编号最多 64 字");
            BigDecimal thickness = child.thicknessMm() != null ? child.thicknessMm() : (BigDecimal) parent.get("thickness_mm");
            check(thickness != null && thickness.compareTo(BigDecimal.ZERO) > 0, "子片厚度必须大于 0");
            String material = child.material() == null || child.material().isBlank()
                    ? Objects.toString(parent.get("material"), null) : child.material().trim();
            String size = child.size() == null || child.size().isBlank()
                    ? Objects.toString(parent.get("size"), null) : child.size().trim();
            String location = child.location() == null || child.location().isBlank()
                    ? Objects.toString(parent.get("location"), null) : child.location().trim();
            try {
                jdbc.update("""
                    INSERT INTO print_film_copy(film_no,print_film_id,film_request_id,parent_film_id,location,status,material,thickness_mm,size,output_time,create_by,create_time)
                    VALUES(?,?,NULL,?,?,?,?,?,?,NOW(3),?,NOW(3))
                    """, filmNo, parent.get("print_film_id"), parentFilmId, location,
                        COPY_AVAILABLE, material, thickness, size, user);
            } catch (DuplicateKeyException error) {
                throw new BusinessException(409, "菲林片编号已存在：" + filmNo);
            }
            long childId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            created.add(childId);
            for (long artworkId : childPatterns.get(index))
                jdbc.update("""
                    INSERT INTO print_film_copy_pattern(copy_id,artwork_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    """, childId, artworkId, user);
        }

        // 母片：已有显式覆盖集合时删掉被拆走的图案，否则把剩余图案落成显式集合，保证下一次拆片口径一致。
        List<Long> explicit = jdbc.queryForList("SELECT artwork_id FROM print_film_copy_pattern WHERE copy_id=?",
                Long.class, parentFilmId);
        if (!explicit.isEmpty()) {
            String placeholders = marks(assigned.size());
            List<Object> args = new ArrayList<>();
            args.add(parentFilmId);
            args.addAll(assigned);
            jdbc.update("DELETE FROM print_film_copy_pattern WHERE copy_id=? AND artwork_id IN (" + placeholders + ")",
                    args.toArray());
        } else {
            for (long artworkId : remainingPatterns)
                jdbc.update("""
                    INSERT INTO print_film_copy_pattern(copy_id,artwork_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    """, parentFilmId, artworkId, user);
        }
        jdbc.update("""
            UPDATE print_film_copy SET status=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3)
            WHERE film_id=?
            """, COPY_REMAINING, user, parentFilmId);

        audit("FILM_COPY", parentFilmId, "splitCopy", parentStatus, COPY_REMAINING, user,
                "拆片 " + created.size() + " 张，拆出图案 " + assigned.size() + " 个，母片剩 " + remainingPatterns.size() + " 个",
                Map.of("childFilmIds", created, "splitPatterns", new ArrayList<>(assigned)));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("parentFilmId", parentFilmId);
        result.put("parentStatus", COPY_REMAINING);
        result.put("revision", revision + 1);
        result.put("childFilmIds", created);
        result.put("splitPatterns", new ArrayList<>(assigned));
        result.put("remainingPatterns", new ArrayList<>(remainingPatterns));
        return result;
    }

    /** 母片实际覆盖的图案：优先显式集合，其次所属菲林号图案，最后回落到版本对应的单个图案。 */
    private Set<Long> effectivePatterns(Map<String, Object> copy) {
        long copyId = idOf(copy, "film_id");
        List<Long> explicit = jdbc.queryForList("SELECT artwork_id FROM print_film_copy_pattern WHERE copy_id=?",
                Long.class, copyId);
        if (!explicit.isEmpty()) return new LinkedHashSet<>(explicit);
        Object printFilmId = copy.get("print_film_id");
        if (printFilmId instanceof Number number) {
            List<Long> byFilm = jdbc.queryForList("SELECT artwork_id FROM print_film_pattern WHERE film_id=?",
                    Long.class, number.longValue());
            if (!byFilm.isEmpty()) return new LinkedHashSet<>(byFilm);
        }
        // 实体片已不带版本（dev-20261201-018），覆盖集合只认菲林号图案或显式 copy_pattern。
        return new LinkedHashSet<>();
    }

    private List<Long> normalizedArtworkIds(List<Long> raw, String emptyMessage) {
        check(raw != null && !raw.isEmpty(), emptyMessage);
        check(raw.size() <= 100, "一个菲林号最多 100 个图案");
        Set<Long> distinct = new LinkedHashSet<>();
        for (Long artworkId : raw) {
            check(artworkId != null && artworkId > 0, "图案ID无效");
            check(distinct.add(artworkId), "图案重复");
        }
        return new ArrayList<>(distinct);
    }

    private void requireArtworks(List<Long> artworkIds) {
        check(query.existingArtworkIds(artworkIds).size() == artworkIds.size(), "存在不存在的图案，请重新选择");
    }

    private static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    private String nextCopyNumber() {
        String no;
        int guard = 0;
        do {
            no = numbers.generateBusinessNumberByType("PRINT_FILM_COPY", "FC-", "yyMM'-'", 3);
            guard++;
        } while (!jdbc.queryForList("SELECT film_id FROM print_film_copy WHERE film_no=?", Long.class, no).isEmpty()
                && guard < 50);
        return no;
    }

    /** 新增动作的本地履历：复用 engineering_resource_maintenance，不另建流水。 */
    private void audit(String type, long id, String action, String before, String after, String operator,
                       String description, Object snapshot) {
        try {
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                    operator,description,result_snapshot,operate_time)
                VALUES(?,?,?,?,?,?,?,?,NOW(3))
                """, type, id, action, before, after, operator, description, json.writeValueAsString(snapshot));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("履历快照格式异常", error);
        }
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }
}
