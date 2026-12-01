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
 * 规则（任务码 dev-20261201-005）：
 * 1）一个菲林号含多个图案；图案必须已存在于 print_artwork。
 * 2）实体片通过 print_film_id 归属菲林号；拆出的子片通过 parent_film_id 指向母片。
 * 3）拆片时子片图案必须取自母片图案，且同一图案只能拆给一张子片。
 * 4）母片拆出子片后状态置 REMAINING（剩余可用），未拆出的图案仍记在母片的 print_film_copy_pattern。
 * 5）查询按单表 + 批量 IN 组装，不做跨表大聚合。
 */
@Service
@RequiredArgsConstructor
public class FilmLayoutService {
    static final String FILM_DRAFT = "DRAFT";
    static final String COPY_AVAILABLE = "AVAILABLE";
    static final String COPY_REMAINING = "REMAINING";

    private final JdbcTemplate jdbc;
    private final RedisSequenceService numbers;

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

    /** 拼版列表：图案数按子查询统计，已出片数用批量 IN 汇总，避免跨表大聚合。 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String keyword, String status) {
        requireSchema();
        StringBuilder sql = new StringBuilder("""
            SELECT f.film_id AS filmId, f.film_no AS filmNo, f.name, f.status, f.remark, f.lock_version AS revision,
                   (SELECT COUNT(*) FROM print_film_pattern p WHERE p.film_id=f.film_id) AS patternCount
            FROM print_film f WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            sql.append(" AND (f.film_no LIKE ? OR f.name LIKE ?)");
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            check(Set.of(FILM_DRAFT, "ISSUED", "DISABLED").contains(status), "菲林号状态无效");
            sql.append(" AND f.status=?");
            args.add(status);
        }
        sql.append(" ORDER BY f.film_id DESC LIMIT 200");
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        if (rows.isEmpty()) return List.of();
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(idOf(row, "filmId"));
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        Map<Long, Integer> issued = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT print_film_id AS filmId, COUNT(*) AS copyCount FROM print_film_copy WHERE print_film_id IN ("
                        + placeholders + ") GROUP BY print_film_id", ids.toArray()))
            if (row.get("filmId") != null) issued.put(idOf(row, "filmId"), ((Number) row.get("copyCount")).intValue());
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("issuedCount", issued.getOrDefault(idOf(row, "filmId"), 0));
            result.add(item);
        }
        return result;
    }

    /** 拼版详情：主档 + 图案 + 实物片，三段单表查询。 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(long filmId) {
        requireSchema();
        Map<String, Object> film = one("""
            SELECT film_id AS filmId, film_no AS filmNo, name, status, remark, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime, update_by AS updateBy, update_time AS updateTime
            FROM print_film WHERE film_id=?
            """, filmId);
        List<Map<String, Object>> patterns = jdbc.queryForList("""
            SELECT p.artwork_id AS artworkId, a.artwork_no AS artworkNo, a.name AS artworkName, p.sort_no AS sortNo
            FROM print_film_pattern p JOIN print_artwork a ON a.artwork_id=p.artwork_id
            WHERE p.film_id=? ORDER BY p.sort_no, p.artwork_id
            """, filmId);
        List<Map<String, Object>> copies = jdbc.queryForList("""
            SELECT film_id AS filmId, film_no AS filmNo, status, location, size, material, thickness_mm AS thicknessMm,
                   parent_film_id AS parentFilmId, lock_version AS revision
            FROM print_film_copy WHERE print_film_id=? ORDER BY film_id
            """, filmId);
        Map<String, Object> result = new LinkedHashMap<>(film);
        result.put("patterns", patterns);
        result.put("copies", copies);
        result.put("patternCount", patterns.size());
        result.put("issuedCount", copies.size());
        return result;
    }

    /** 新建菲林号：编号由序号服务生成，图案一次写入，重复编号按 409 返回。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> create(FilmLayoutCommands.CreateFilm command) {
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
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("filmNo", filmNo);
        result.put("status", FILM_DRAFT);
        result.put("revision", 0);
        result.put("patternCount", artworkIds.size());
        return result;
    }

    /**
     * 拆片：母片必须是可用或剩余可用；子片图案 ⊆ 母片图案、子片之间不重复；
     * 拆完母片置 REMAINING，并把未拆出的图案留在母片的覆盖集合里。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> split(long parentFilmId, FilmLayoutCommands.Split command) {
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
                    INSERT INTO print_film_copy(film_no,version_id,print_film_id,film_request_id,parent_film_id,location,status,material,thickness_mm,size,output_time,create_by,create_time)
                    VALUES(?,?,?,NULL,?,?,?,?,?,?,NOW(3),?,NOW(3))
                    """, filmNo, parent.get("version_id"), parent.get("print_film_id"), parentFilmId, location,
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
            String placeholders = String.join(",", Collections.nCopies(assigned.size(), "?"));
            List<Object> args = new ArrayList<>();
            args.add(parentFilmId);
            args.addAll(assigned);
            jdbc.update("DELETE FROM print_film_copy_pattern WHERE copy_id=? AND artwork_id IN (" + placeholders + ")",
                    args.toArray());
        } else {
            Set<Long> remaining = new LinkedHashSet<>(parentPatterns);
            remaining.removeAll(assigned);
            for (long artworkId : remaining)
                jdbc.update("""
                    INSERT INTO print_film_copy_pattern(copy_id,artwork_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    """, parentFilmId, artworkId, user);
        }
        jdbc.update("""
            UPDATE print_film_copy SET status=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3)
            WHERE film_id=?
            """, COPY_REMAINING, user, parentFilmId);

        Set<Long> remainingPatterns = new LinkedHashSet<>(parentPatterns);
        remainingPatterns.removeAll(assigned);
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
        Object versionId = copy.get("version_id");
        if (versionId instanceof Number number) {
            Long artworkId = jdbc.queryForObject("SELECT artwork_id FROM print_artwork_version WHERE version_id=?",
                    Long.class, number.longValue());
            if (artworkId != null) return new LinkedHashSet<>(Set.of(artworkId));
        }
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
        String placeholders = String.join(",", Collections.nCopies(artworkIds.size(), "?"));
        List<Long> found = jdbc.queryForList("SELECT artwork_id FROM print_artwork WHERE artwork_id IN (" + placeholders + ")",
                Long.class, artworkIds.toArray());
        check(found.size() == artworkIds.size(), "存在不存在的图案，请重新选择");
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

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }
}
