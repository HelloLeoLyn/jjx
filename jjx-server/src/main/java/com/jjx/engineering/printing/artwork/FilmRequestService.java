package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.jjx.engineering.printing.artwork.ArtworkCommands.*;

/**
 * 出片申请与回片（dev-20261127-002 / dev-20261201-010 / dev-20261201-018 / dev-20261201-021）。
 * 口径：出片主体是菲林号（print_film，可含多图案、可跨产品）；实体片不带版本，
 * 覆盖图案写 print_film_copy_pattern；样式不参与出片，只影响制版/印刷。
 */
@Service
@RequiredArgsConstructor
public class FilmRequestService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final RedisSequenceService numbers;

    /** 迁移 411 是否已部署：实体片已无 version_id、申请以 film_id 为主体。 */
    static boolean schemaReady(JdbcTemplate jdbc) {
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
            AND ((TABLE_NAME='print_film_request' AND COLUMN_NAME='film_id')
              OR (TABLE_NAME='print_film_copy' AND COLUMN_NAME='print_film_id')
              OR (TABLE_NAME='print_film_copy' AND COLUMN_NAME='film_request_id'))
            """, Integer.class);
        return count != null && count == 3;
    }

    private void requireSchema() {
        if (!schemaReady(jdbc)) throw new BusinessException(409, "出片申请结构尚未部署，请先完成迁移411");
    }

    private Map<String, Object> one(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty()) throw new BusinessException(404, "出片申请或所属菲林号不存在");
        return rows.getFirst();
    }

    private int received(long requestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM print_film_copy WHERE film_request_id=?", Integer.class, requestId);
    }

    /** 按图案查申请：先取该图案所在的菲林号，再按菲林号取申请（单表 + 批量 IN）。 */
    @Transactional(readOnly = true)
    public List<FilmRequestView> list(long artworkId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        requireSchema();
        List<Long> filmIds = jdbc.queryForList("SELECT film_id FROM print_film_pattern WHERE artwork_id=? ORDER BY film_id",
                Long.class, artworkId);
        if (filmIds.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>(filmIds);
        String marks = String.join(",", Collections.nCopies(filmIds.size(), "?"));
        return jdbc.query("""
            SELECT r.*, (SELECT COUNT(*) FROM print_film_copy f WHERE f.film_request_id=r.request_id) AS received_quantity
            FROM print_film_request r WHERE r.film_id IN (""" + marks + ") ORDER BY r.request_id DESC",
            (rs, index) -> {
                int total = rs.getInt("requested_quantity"), returned = rs.getInt("received_quantity");
                return new FilmRequestView(rs.getLong("request_id"), rs.getString("request_no"), rs.getLong("film_id"),
                        total, returned, total - returned, FilmRequestView.Progress.from(total, returned).name(),
                        rs.getString("material"), rs.getBigDecimal("thickness_mm"), rs.getString("size"),
                        rs.getObject("due_date", java.time.LocalDate.class), rs.getString("remark"),
                        rs.getInt("lock_version"), rs.getString("create_by"),
                        rs.getTimestamp("create_time").toLocalDateTime());
            }, args.toArray());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> execute(boolean receipt, long target, FilmRequestCommands command) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        command.validate();
        requireSchema();
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        String action = receipt ? "receiveCopies" : "applyFilm";
        try {
            String hash = Sha256Utils.ofText(json.writeValueAsString(List.of(action, target, user, command)));
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,operator,request_id,request_hash)
                VALUES('FILM_REQUEST',?,?,?,?,?) ON DUPLICATE KEY UPDATE maintenance_id=maintenance_id
                """, target, action, user, command.requestId(), hash);
            var event = one("SELECT request_hash,result_snapshot FROM engineering_resource_maintenance WHERE request_id=? FOR UPDATE", command.requestId());
            if (!hash.equals(event.get("request_hash"))) throw new BusinessException(409, "请求号已用于不同的出片操作");
            if (event.get("result_snapshot") != null) return json.readValue(event.get("result_snapshot").toString(), new TypeReference<>() {});
            var result = receipt ? receive(target, command, user) : apply(target, command, user);
            jdbc.update("""
                UPDATE engineering_resource_maintenance SET resource_id=?,after_status=?,description=?,result_snapshot=? WHERE request_id=?
                """, result.get("requestId"), result.get("progress"), command.remark(), json.writeValueAsString(result), command.requestId());
            if (workflowNotifications != null) workflowNotifications.after(receipt, result, command.requestId(), user);
            return result;
        } catch (DuplicateKeyException error) {
            throw new BusinessException(409, "菲林片编号或申请编号已存在，请检查重复编号");
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("出片履历格式异常", error);
        }
    }

    @org.springframework.beans.factory.annotation.Autowired private FilmRequestWorkflowNotifications workflowNotifications;

    /** 按菲林号申请出片：菲林号必须存在、未停用且至少含一个图案。 */
    private Map<String, Object> apply(long filmId, FilmRequestCommands command, String user) {
        command.validateApplication();
        var film = one("SELECT film_id,film_no,status,lock_version FROM print_film WHERE film_id=? FOR UPDATE", filmId);
        check(!"DISABLED".equals(Objects.toString(film.get("status"), "")), "菲林号已停用，不能申请出片");
        Integer patterns = jdbc.queryForObject("SELECT COUNT(*) FROM print_film_pattern WHERE film_id=?", Integer.class, filmId);
        check(patterns != null && patterns > 0, "该菲林号还没有图案，不能申请出片");
        int revision = ((Number) film.get("lock_version")).intValue();
        if (command.expectedRevision() != revision) throw new BusinessException(409, "菲林号已变化，请重新加载后申请");
        int quantity = command.quantity().intValueExact();
        String no = numbers.generateBusinessNumberByType("PRINT_FILM_REQUEST", "CP-", "yyMM'-'", 3);
        jdbc.update("""
            INSERT INTO print_film_request(request_no,film_id,requested_quantity,material,thickness_mm,size,due_date,remark,create_by,create_time)
            VALUES(?,?,?,?,?,?,?,?,?,NOW(3))
            """, no, filmId, quantity, command.material().trim(), command.thicknessMm(), command.size().trim(),
                command.dueDate(), command.remark(), user);
        long requestId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        // 出片申请成功即置「已出片」（dev-20261201-021）：本卡唯一需要的 print_film.status 写入，停用入口不在本卡范围。
        jdbc.update("UPDATE print_film SET status=? WHERE film_id=? AND status<>?",
                FilmLayoutService.FILM_ISSUED, filmId, FilmLayoutService.FILM_ISSUED);
        Map<String, Object> created = new LinkedHashMap<>();
        created.put("requestId", requestId);
        created.put("requestNo", no);
        created.put("filmId", filmId);
        created.put("filmNo", film.get("film_no"));
        created.put("requestedQuantity", quantity);
        created.put("receivedQuantity", 0);
        created.put("remainingQuantity", quantity);
        created.put("progress", FilmRequestView.Progress.PENDING.name());
        created.put("revision", 0);
        return created;
    }

    /** 回片：生成不带版本的实体片，覆盖图案 = 该菲林号全部图案。 */
    private Map<String, Object> receive(long requestId, FilmRequestCommands command, String user) throws JsonProcessingException {
        command.validateReceipt();
        var request = one("SELECT * FROM print_film_request WHERE request_id=? FOR UPDATE", requestId);
        Object filmValue = request.get("film_id");
        if (!(filmValue instanceof Number filmNumber))
            throw new BusinessException(409, "该申请是历史按版本申请，不能再回片，请按菲林号重新申请");
        long filmId = filmNumber.longValue();
        var film = one("SELECT film_id,film_no,status FROM print_film WHERE film_id=? FOR UPDATE", filmId);
        check(!"DISABLED".equals(Objects.toString(film.get("status"), "")), "菲林号已停用，不能回片");
        int revision = ((Number) request.get("lock_version")).intValue();
        if (command.expectedRevision() != revision) throw new BusinessException(409, "出片申请已有新的回片记录，请重新加载");
        int total = ((Number) request.get("requested_quantity")).intValue(), before = received(requestId);
        check(command.copies().size() <= total - before, "本次回片张数不能超过未回张数");
        Set<String> names = new HashSet<>();
        for (var copy : command.copies()) if (copy.filmNo() != null && !copy.filmNo().isBlank())
            check(names.add(copy.filmNo().trim().toUpperCase(Locale.ROOT)), "本次回片的菲林片编号不能重复");
        List<Long> ids = new ArrayList<>();
        for (var copy : command.copies()) {
            String filmNo = copy.filmNo() == null || copy.filmNo().isBlank() ? nextFilmNumber() : copy.filmNo().trim();
            jdbc.update("""
                INSERT INTO print_film_copy(film_no,print_film_id,film_request_id,location,status,material,thickness_mm,size,output_time,create_by,create_time)
                VALUES(?,?,?,?,'AVAILABLE',?,?,?,NOW(3),?,NOW(3))
                """, filmNo, filmId, requestId, copy.location().trim(), request.get("material"), request.get("thickness_mm"),
                request.get("size"), user);
            long copyId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            ids.add(copyId);
            copyPatterns(copyId, filmId, user);
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,after_status,operator,result_snapshot)
                VALUES('FILM_COPY',?,'receiveCopy','AVAILABLE',?,?)
                """, copyId, user, json.writeValueAsString(Map.of("filmRequestId", requestId, "filmNo", filmNo,
                    "location", copy.location().trim(), "printFilmId", filmId)));
        }
        jdbc.update("UPDATE print_film_request SET lock_version=lock_version+1 WHERE request_id=?", requestId);
        int returned = before + ids.size();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", requestId);
        result.put("filmId", filmId);
        result.put("filmNo", film.get("film_no"));
        result.put("requestedQuantity", total);
        result.put("receivedQuantity", returned);
        result.put("remainingQuantity", total - returned);
        result.put("progress", FilmRequestView.Progress.from(total, returned).name());
        result.put("revision", revision + 1);
        result.put("filmIds", ids);
        return result;
    }

    /** 实体片覆盖集合 = 该菲林号全部图案（单表查询，§17）。 */
    private void copyPatterns(long copyId, long filmId, Object user) {
        for (Long artworkId : jdbc.queryForList("SELECT artwork_id FROM print_film_pattern WHERE film_id=? ORDER BY artwork_id",
                Long.class, filmId))
            jdbc.update("""
                INSERT INTO print_film_copy_pattern(copy_id,artwork_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                ON DUPLICATE KEY UPDATE artwork_id=artwork_id
                """, copyId, artworkId, user);
    }

    /** 菲林片统一按 FC-YYMM-### 取号，与拆片共用同一规则（dev-20261201-016）。 */
    private String nextFilmNumber() {
        String no;
        int guard = 0;
        do {
            no = numbers.generateBusinessNumberByType("PRINT_FILM_COPY", "FC-", "yyMM'-'", 3);
            guard++;
        } while (!jdbc.queryForList("SELECT film_id FROM print_film_copy WHERE film_no=?", Long.class, no).isEmpty() && guard < 50);
        return no;
    }

    /** 通知/跳转上下文：返回申请、菲林号与首个图案，供前端定位。 */
    public Map<String, Object> context(long requestId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        var request = one("SELECT request_id,request_no,film_id FROM print_film_request WHERE request_id=?", requestId);
        Object filmValue = request.get("film_id");
        if (!(filmValue instanceof Number filmNumber)) throw new BusinessException(409, "该申请没有关联菲林号");
        long filmId = filmNumber.longValue();
        Long artworkId = jdbc.queryForObject("SELECT artwork_id FROM print_film_pattern WHERE film_id=? ORDER BY sort_no,artwork_id LIMIT 1",
                Long.class, filmId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", request.get("request_id"));
        result.put("requestNo", request.get("request_no"));
        result.put("filmId", filmId);
        result.put("artworkId", artworkId);
        return result;
    }
}
