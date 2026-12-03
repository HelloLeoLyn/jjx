package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 印刷三对象模型服务（任务码 dev-20261202-003）：档案（叶子/组合）、样式（独立多对多）、实体片、出片申请。
 * 口径：无样式图案不允许入档案；组合成员固定，只能通过拆片变化；不设业务限制，只留痕。
 */
@Service
@RequiredArgsConstructor
public class FilmService {
    static final String BIZ_TYPE = "PRINT_FILM";
    static final String STATUS_ACTIVE = "ACTIVE";
    static final String STYLE_DRAFT = "DRAFT";
    static final String COPY_AVAILABLE = "AVAILABLE";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;
    private final RedisSequenceService numbers;
    private final FilmQuery query;
    private final StyleDeletionRepository styleDeletion;

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }

    private String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(String keyword, String status, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        List<Map<String, Object>> rows = query.films(keyword, status, size, (page - 1) * size);
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(((Number) row.get("filmId")).longValue());
        Map<Long, Integer> styles = query.styleCounts(ids);
        Map<Long, Integer> children = query.childCounts(ids);
        Map<Long, Integer> copies = query.copyCounts(ids);
        Map<Long, Integer> openRequests = query.openRequestCounts(ids);
        Map<Long, Integer> subtreeStyles = query.subtreeStyleCounts(ids);
        List<Map<String, Object>> records = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            long filmId = ((Number) row.get("filmId")).longValue();
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("styleCount", styles.getOrDefault(filmId, 0));
            item.put("childCount", children.getOrDefault(filmId, 0));
            item.put("copyCount", copies.getOrDefault(filmId, 0));
            item.put("openRequestCount", openRequests.getOrDefault(filmId, 0));
            item.put("subtreeStyleCount", subtreeStyles.getOrDefault(filmId, 0));
            item.put("kind", children.getOrDefault(filmId, 0) > 0 ? "COMPOSITE" : "LEAF");
            records.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", query.filmCount(keyword, status));
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long filmId) {
        Map<String, Object> film = query.film(filmId);
        if (film == null) throw new BusinessException(404, "档案不存在");
        List<Long> subtree = query.selfAndDescendants(filmId);
        List<Map<String, Object>> styles = query.stylesOfFilms(subtree);
        List<Long> children = query.childFilmIds(filmId);
        Map<String, Object> result = new LinkedHashMap<>(film);
        result.put("styles", styles);
        result.put("childFilmIds", children);
        result.put("copies", query.copiesOfFilm(filmId));
        result.put("requests", query.requests(BIZ_TYPE, filmId));
        result.put("kind", children.isEmpty() ? "LEAF" : "COMPOSITE");
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> create(FilmCommands.Create command) {
        String user = requireUser();
        check(command != null, "缺少档案信息");
        boolean composite = command.childFilmIds() != null && !command.childFilmIds().isEmpty();
        if (!composite) check(command.styles() != null && !command.styles().isEmpty(), "没有样式的图案不能加入档案");
        String filmNo = command.filmNo() == null || command.filmNo().isBlank()
                ? numbers.generateBusinessNumberByType("PRINT_FILM", "FL-", "yyMM'-'", 4)
                : command.filmNo().trim();
        check(filmNo.length() <= 64, "档案编号最多 64 字");
        boolean leaf;
        long filmId;
        List<Long> styleIds = new ArrayList<>();
        try {
            jdbc.update("""
                INSERT INTO film(film_no,name,design_file_id,status,create_by,create_time)
                VALUES(?,?,?,?,?,NOW(3))
                """, filmNo, optionalText(command.name(), 200, "名称"), command.designFileId(), STATUS_ACTIVE, user);
            filmId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        } catch (DuplicateKeyException error) {
            throw new BusinessException(409, "档案编号已存在：" + filmNo);
        }
        if (composite) {
            List<Long> children = distinct(command.childFilmIds());
            check(children.size() >= 2, "组合至少需要两个成员");
            for (long childId : children) {
                check(childId != filmId, "不能把自己加入组合");
                Map<String, Object> child = query.film(childId);
                check(child != null, "组合成员不存在：" + childId);
                check(child.get("parentFilmId") == null, "成员已属于其他组合：" + childId);
            }
            for (long childId : children)
                jdbc.update("UPDATE film SET parent_film_id=?, update_by=?, update_time=NOW(3) WHERE film_id=?",
                        filmId, user, childId);
            leaf = false;
        } else {
            styleIds = attachStyles(filmId, command.styles(), user);
            leaf = true;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("filmNo", filmNo);
        result.put("kind", leaf ? "LEAF" : "COMPOSITE");
        result.put("revision", 0);
        result.put("styleIds", styleIds);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> update(long filmId, FilmCommands.Update command) {
        String user = requireUser();
        Map<String, Object> film = query.film(filmId);
        if (film == null) throw new BusinessException(404, "档案不存在");
        int revision = ((Number) film.get("revision")).intValue();
        check(command != null && command.expectedRevision() == revision, "档案已变化，请刷新后重试");
        boolean composite = !query.childFilmIds(filmId).isEmpty();
        check(!composite || command.styles() == null || command.styles().isEmpty(),
                "组合成员固定，只能通过拆片变化，不能直接编辑样式");
        Long oldDesignFileId = film.get("designFileId") instanceof Number number ? number.longValue() : null;
        Long newDesignFileId = command.designFileId();
        boolean changingDesign = newDesignFileId != null && !newDesignFileId.equals(oldDesignFileId);
        if (changingDesign)
            check(query.activeRequestCount(BIZ_TYPE, filmId) == 0, "档案已出片，设计图已锁定，不能更换");
        jdbc.update("UPDATE film SET name=?, design_file_id=COALESCE(?,design_file_id), design_source_json=IF(?,NULL,design_source_json), lock_version=lock_version+1, update_by=?, update_time=NOW(3) WHERE film_id=?",
                optionalText(command.name(), 200, "名称"), command.designFileId(), changingDesign, user, filmId);
        List<Long> createdIds = new ArrayList<>();
        if (command.styles() != null) {
            List<Long> before = query.styleIdsOfFilms(List.of(filmId));
            Set<Long> target = new LinkedHashSet<>();
            for (FilmCommands.StyleInput input : command.styles()) {
                if (input == null) continue;
                if (input.styleId() != null) target.add(input.styleId());
            }
            Map<Long, String> statuses = query.styleStatuses(target);
            for (long styleId : target) {
                check(statuses.containsKey(styleId), "样式不存在：" + styleId);
            }
            List<Long> removed = new ArrayList<>(before);
            removed.removeAll(target);
            for (long styleId : removed) requireNoCopyCoverage(styleId);
            for (long styleId : removed)
                jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", filmId, styleId);
            // 已有历史引用可保留；新增引用不得选择停用样式。
            attachStyles(filmId, command.styles().stream()
                    .filter(input -> input != null && input.styleId() != null && !before.contains(input.styleId()))
                    .toList(), user);
            for (FilmCommands.StyleInput input : command.styles()) {
                if (input == null || input.styleId() != null) continue;
                long newStyleId = createStyleInternal(input, user);
                createdIds.add(newStyleId);
                jdbc.update("""
                    INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    ON DUPLICATE KEY UPDATE style_id=style_id
                    """, filmId, newStyleId, user);
            }
        }
        if (!composite) check(!query.styleIdsOfFilms(List.of(filmId)).isEmpty(), "没有样式的图案不能保留在档案中");
        if (changingDesign) recordDesignChange(filmId, oldDesignFileId, newDesignFileId, user);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("revision", revision + 1);
        List<Long> orderedStyleIds = new ArrayList<>();
        int createdIndex = 0;
        if (command.styles() != null) for (FilmCommands.StyleInput input : command.styles()) {
            if (input == null) continue;
            if (input.styleId() != null) orderedStyleIds.add(input.styleId());
            else if (createdIndex < createdIds.size()) orderedStyleIds.add(createdIds.get(createdIndex++));
        }
        result.put("styleIds", orderedStyleIds);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> styles(String keyword, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        List<Map<String, Object>> rows = query.styles(keyword, size, (page - 1) * size);
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(((Number) row.get("styleId")).longValue());
        Map<Long, Integer> refs = query.filmRefCounts(ids);
        Map<Long, Integer> copyRefs = query.copyRefCounts(ids);
        List<String> styleNos = new ArrayList<>();
        for (Map<String, Object> row : rows) styleNos.add(Objects.toString(row.get("styleNo"), ""));
        Map<String, Integer> plateRefs = query.plateRefCounts(styleNos);
        java.util.Set<Long> productIds = new LinkedHashSet<>();
        for (Map<String, Object> row : rows)
            if (row.get("productId") instanceof Number number) productIds.add(number.longValue());
        Map<Long, Map<String, Object>> products = new LinkedHashMap<>();
        for (Map<String, Object> product : query.productsByIds(productIds))
            products.put(((Number) product.get("productId")).longValue(), product);
        List<Map<String, Object>> records = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            long styleId = ((Number) row.get("styleId")).longValue();
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("filmRefCount", refs.getOrDefault(styleId, 0));
            item.put("copyRefCount", copyRefs.getOrDefault(styleId, 0));
            item.put("plateRefCount", plateRefs.getOrDefault(Objects.toString(row.get("styleNo"), ""), 0));
            item.put("filmIds", query.filmIdsOfStyle(styleId));
            if (row.get("productId") instanceof Number number) {
                Map<String, Object> product = products.get(number.longValue());
                if (product != null) {
                    item.put("productCode", product.get("productCode"));
                    item.put("productName", product.get("productName"));
                }
            }
            records.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", query.styleCount(keyword));
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    /** 样式详情按精确ID取值，关联展示逐表批量查询后组装，不以搜索页代替详情。 */
    @Transactional(readOnly = true)
    public Map<String, Object> styleDetail(long styleId) {
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在，请刷新列表");
        Map<String, Object> result = new LinkedHashMap<>(style);
        List<Long> filmIds = query.filmIdsOfStyle(styleId);
        result.put("filmIds", filmIds);
        result.put("films", query.filmsByIds(filmIds));
        if (style.get("productId") instanceof Number productId) {
            List<Map<String, Object>> products = query.productsByIds(List.of(productId.longValue()));
            if (!products.isEmpty()) {
                result.put("productCode", products.getFirst().get("productCode"));
                result.put("productName", products.getFirst().get("productName"));
            }
        }
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> createStyle(FilmCommands.StyleInput input) {
        String user = requireUser();
        check(input != null, "缺少样式信息");
        long styleId = createStyleInternal(input, user);
        syncStyleFilms(styleId, input.filmIds() == null ? List.of() : input.filmIds(), user);
        Map<String, Object> result = new LinkedHashMap<>(query.style(styleId));
        result.put("filmIds", query.filmIdsOfStyle(styleId));
        result.put("revision", 0);
        return result;
    }

    /** 编辑前判定：列表不做逐行校验，点编辑时调一次。 */
    @Transactional(readOnly = true)
    public Map<String, Object> styleEditable(long styleId) {
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        String status = Objects.toString(style.get("status"), "");
        boolean active = STATUS_ACTIVE.equals(status);
        boolean disabled = "DISABLED".equals(status);
        boolean referenced = query.copyCoverageOfStyle(styleId) > 0
                || query.plateRefCountOfStyle(Objects.toString(style.get("styleNo"), "")) > 0;
        String reason = active ? "样式已启用，不可修改；请停用后另建"
                : disabled ? "样式已停用，不可修改；请新建替代样式"
                : referenced ? "样式已被实体片或网版引用，不可修改；请复制为新样式"
                : null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("styleId", styleId);
        result.put("editable", reason == null);
        result.put("reason", reason);
        result.put("status", status);
        return result;
    }

    /** 启用/停用：启用=定稿锁定；停用后仍被引用时同样不可改。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> changeStyleStatus(long styleId, String target) {
        throw new BusinessException(409,"请通过停用影响确认或填写原因后重新启用");
    }

    @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
    public Map<String,Object> activateStyle(long styleId,FilmCommands.Activate input){
        String user=requireUser();
        check(input!=null&&input.expectedRevision()!=null,"请刷新样式版本");
        String reason=input.reason()==null?"":input.reason().trim();
        check(!reason.isEmpty()&&reason.length()<=300,"启用原因必填且不超过300字");
        styleDeletion.activate(styleId,input.expectedRevision(),reason,user);
        return Map.of("styleId",styleId,"status",STATUS_ACTIVE,"revision",input.expectedRevision()+1);
    }

    /** 删除规则只在后端维护；行锁与外键保护并发启用、关联及删除。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void deleteStyle(long styleId, int expectedRevision) {
        String user = requireUser();
        StyleDeletionRepository.Style style = styleDeletion.lock(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在，请刷新列表");
        check(style.revision() == expectedRevision, "样式已变化，请刷新后重试");
        check(STYLE_DRAFT.equals(style.status()), "只能删除未启用的草稿样式；已启用或停用的样式请保留");
        check(query.filmIdsOfStyle(styleId).isEmpty(), "样式已关联菲林档案，不能删除，请先解除关联");
        check(query.copyCoverageOfStyle(styleId) == 0, "样式已被实体片引用，不能删除");
        check(query.plateRefCountOfStyle(style.styleNo()) == 0, "样式已被网版引用，不能删除");
        try {
            check(styleDeletion.delete(style) == 1, "样式已变化，请刷新后重试");
        } catch (org.springframework.dao.DataIntegrityViolationException error) {
            throw new BusinessException(422, "样式已被引用，不能删除，请刷新列表");
        }
        styleDeletion.recordDeletion(style, user);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> updateStyle(long styleId, FilmCommands.StyleInput input) {
        String user = requireUser();
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        check(!"DISABLED".equals(Objects.toString(style.get("status"), "")), "样式已停用，不可编辑；请重新启用或另建新样式");
        check(input != null, "缺少样式信息");
        int revision = ((Number) style.get("revision")).intValue();
        check(input.expectedRevision() != null && input.expectedRevision() == revision, "样式已变化，请刷新后重试");
        String name = optionalText(input.name(), 200, "样式名称");
        check(name != null, "请填写样式名称");
        if (input.mesh() != null) check(input.mesh() > 0, "目数必须大于 0");
        String status = optionalText(input.status(), 20, "状态");
        check(status==null||status.equals(style.get("status")),"编辑不能改变启停状态，请使用启用或停用影响确认入口");
        check(status == null || STATUS_ACTIVE.equals(status) || "DISABLED".equals(status) || STYLE_DRAFT.equals(status),
                "样式状态只能是 DRAFT、ACTIVE 或 DISABLED");
        boolean clearImage = Boolean.TRUE.equals(input.clearImage());
        List<Long> beforeFilmIds = query.filmIdsOfStyle(styleId);
        // 79：被实体片或网版引用的样式，身份字段不允许改，只能停用/启用后另建；洗版/作废的版也算引用。
        boolean referenced = query.copyCoverageOfStyle(styleId) > 0
                || query.plateRefCountOfStyle(Objects.toString(style.get("styleNo"), "")) > 0;
        boolean active = STATUS_ACTIVE.equals(Objects.toString(style.get("status"), ""));
        boolean identityChanged = changed(name, style.get("name"))
                || changed(input.colorNo(), style.get("colorNo"))
                || changed(input.inkNo(), style.get("inkNo"))
                || changed(input.inkMaterialId(), style.get("inkMaterialId"))
                || changed(input.printSide(), style.get("printSide"))
                || changed(input.finish(), style.get("finish"))
                || changed(input.mesh(), style.get("mesh"));
        if (active) check(!identityChanged, "样式已启用，不可修改；请停用后另建新样式");
        else if (referenced) check(!identityChanged, "样式已被实体片或网版引用，身份字段不可修改；请停用后另建新样式");
        // 启用后不允许退回草稿，只能停用并另建，避免绕过锁。
        check(!(active && STYLE_DRAFT.equals(Objects.toString(status, ""))), "启用后不能退回草稿，请停用后另建");
        jdbc.update("""
            UPDATE style SET name=?,
                   image_file_id=CASE WHEN ? THEN NULL ELSE COALESCE(?,image_file_id) END,
                   product_id=COALESCE(?,product_id),
                   color_no=?,ink_no=?,ink_material_id=COALESCE(?,ink_material_id),print_side=?,finish=?,mesh=?,status=COALESCE(?,status),
                   lock_version=lock_version+1, update_by=?,update_time=NOW(3) WHERE style_id=?
            """, name, clearImage, input.imageFileId(), input.productId(),
                optionalText(input.colorNo(), 100, "色号"), optionalText(input.inkNo(), 200, "油墨"),
                input.inkMaterialId(),
                optionalText(input.printSide(), 10, "印法"), optionalText(input.finish(), 100, "表面效果"),
                input.mesh(), status, user, styleId);
        if (input.filmIds() != null) syncStyleFilms(styleId, input.filmIds(), user);
        Map<String, Object> after = query.style(styleId);
        boolean changed = identityChanged
                || (status != null && !status.equals(style.get("status")))
                || (clearImage && style.get("imageFileId") != null)
                || (input.imageFileId() != null && !input.imageFileId().equals(
                        style.get("imageFileId") instanceof Number imageNumber ? imageNumber.longValue() : null))
                || (input.productId() != null && !input.productId().equals(
                        style.get("productId") instanceof Number productNumber ? productNumber.longValue() : null))
                || !query.filmIdsOfStyle(styleId).equals(beforeFilmIds);
        if (changed) recordStyleChange(styleId, style, after, beforeFilmIds, user);
        Map<String, Object> result = new LinkedHashMap<>(after);
        result.put("filmIds", query.filmIdsOfStyle(styleId));
        result.put("revision", revision + 1);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> copies(String keyword, String status, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        List<Map<String, Object>> rows = query.copies(keyword, status, size, (page - 1) * size);
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(((Number) row.get("copyId")).longValue());
        Map<Long, Integer> styles = query.copyStyleCounts(ids);
        List<Map<String, Object>> records = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("styleCount", styles.getOrDefault(((Number) row.get("copyId")).longValue(), 0));
            records.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", query.copyCountAll(keyword, status));
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    /** 出片申请：写系统级 biz_request（PRINT_FILM），不动档案。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> issue(long filmId, FilmCommands.Issue command) {
        String user = requireUser();
        Map<String, Object> film = query.film(filmId);
        if (film == null) throw new BusinessException(404, "档案不存在");
        check(!STATUS_ACTIVE.equals("") && !"DISABLED".equals(Objects.toString(film.get("status"), "")), "档案已停用，不能出片");
        check(command != null && command.quantity() != null && command.quantity().signum() > 0, "申请数量必须大于 0");
        check(command.quantity().compareTo(new BigDecimal("5000")) <= 0, "单次申请数量过大");
        check(film.get("designFileId") != null, "请先上传完整菲林设计图再出片");
        List<Long> subtree = query.selfAndDescendants(filmId);
        check(!query.styleIdsOfFilms(subtree).isEmpty(), "档案没有样式，不能出片");
        String requestNo = numbers.generateBusinessNumberByType("PRINT_REQUEST", "BR-", "yyMM'-'", 4);
        jdbc.update("""
            INSERT INTO biz_request(request_no,biz_type,biz_id,quantity,unit,due_date,status,remark,create_by,create_time)
            VALUES(?,?,?,?,?,?,'PENDING',?,?,NOW(3))
            """, requestNo, BIZ_TYPE, filmId, command.quantity(), optionalText(command.unit(), 20, "单位"),
                command.dueDate(), optionalText(command.remark(), 500, "说明"), user);
        long requestId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", requestId);
        result.put("requestNo", requestNo);
        result.put("filmId", filmId);
        result.put("status", "PENDING");
        result.put("warnings",query.stylesOfFilms(subtree).stream().filter(s->FilmEngineeringQuery.STYLE_DISABLED.equals(s.get("status"))).map(s->"样式 "+s.get("styleNo")+" 已停用；本次出片保留历史引用").distinct().toList());
        return result;
    }

    /** 回片：按申请生成实体片，覆盖样式 = 该档案（含组合成员）全部样式；申请状态按回齐情况更新。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> receive(long filmId, long requestId, FilmCommands.Receive command) {
        String user = requireUser();
        if (query.film(filmId) == null) throw new BusinessException(404, "档案不存在");
        Map<String, Object> request = query.request(requestId);
        if (request == null) throw new BusinessException(404, "出片申请不存在");
        check(BIZ_TYPE.equals(Objects.toString(request.get("bizType"), "")), "该申请不属于印刷出片");
        check(((Number) request.get("bizId")).longValue() == filmId, "申请与档案不一致");
        check(command != null && command.copies() != null && !command.copies().isEmpty(), "请填写本次回片");
        check(command.copies().size() <= 500, "单次回片张数过多");
        int quantity = ((Number) request.get("quantity")).intValue();
        Integer received = jdbc.queryForObject("SELECT COUNT(*) FROM film_copy WHERE request_id=?", Integer.class, requestId);
        int before = received == null ? 0 : received;
        check(before + command.copies().size() <= quantity, "本次回片张数不能超过未回张数");
        List<Long> subtree = query.selfAndDescendants(filmId);
        List<Long> styleIds = query.styleIdsOfFilms(subtree);
        List<Long> copyIds = new ArrayList<>();
        for (FilmCommands.CopyInput copy : command.copies()) {
            check(copy != null, "回片信息不能为空");
            String copyNo = copy.copyNo() == null || copy.copyNo().isBlank()
                    ? numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4)
                    : copy.copyNo().trim();
            try {
                jdbc.update("""
                    INSERT INTO film_copy(copy_no,film_id,request_id,status,location,size,material,thickness_mm,create_by,create_time)
                    VALUES(?,?,?,?,?,?,?,?,?,NOW(3))
                    """, copyNo, filmId, requestId, COPY_AVAILABLE, optionalText(copy.location(), 200, "位置"),
                        optionalText(copy.size(), 100, "尺寸"), optionalText(copy.material(), 200, "材质"),
                        copy.thicknessMm(), user);
            } catch (DuplicateKeyException error) {
                throw new BusinessException(409, "实体片编号已存在：" + copyNo);
            }
            long copyId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            copyIds.add(copyId);
            for (long styleId : styleIds)
                jdbc.update("""
                    INSERT INTO film_copy_style(copy_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    ON DUPLICATE KEY UPDATE style_id=style_id
                    """, copyId, styleId, user);
        }
        int total = before + copyIds.size();
        String status = total >= quantity ? "DONE" : "PARTIAL";
        jdbc.update("UPDATE biz_request SET status=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3) WHERE request_id=?",
                status, user, requestId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", requestId);
        result.put("filmId", filmId);
        result.put("copyIds", copyIds);
        result.put("receivedQuantity", total);
        result.put("requestedQuantity", quantity);
        result.put("status", status);
        return result;
    }

    /** 拆片：母片拆出若干子档案与子片；样式一次性分配、一个样式只能给一个子档案；允许拆空，只留痕。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> split(long filmId, long copyId, FilmCommands.Split command) {
        String user = requireUser();
        if (query.film(filmId) == null) throw new BusinessException(404, "档案不存在");
        Map<String, Object> copy = query.copy(copyId);
        if (copy == null) throw new BusinessException(404, "实体片不存在");
        check(((Number) copy.get("filmId")).longValue() == filmId, "实体片不属于该档案");
        check(!"DESTROYED".equals(Objects.toString(copy.get("status"), "")), "已销毁的实体片不能拆");
        check(command != null && command.children() != null && !command.children().isEmpty(), "请至少建一个子档案");
        Map<Long, String> filmStyles = new LinkedHashMap<>();
        for (Map<String, Object> row : query.stylesOfFilms(List.of(filmId)))
            filmStyles.put(((Number) row.get("styleId")).longValue(), Objects.toString(row.get("styleNo"), ""));
        Set<Long> assigned = new LinkedHashSet<>();
        for (FilmCommands.SplitChild child : command.children()) {
            check(child != null && child.designFileId() != null, "每个子档案必须有自己的设计图");
            check(child.styleIds() != null && !child.styleIds().isEmpty(), "每个子档案至少分配一个样式");
            for (Long styleId : child.styleIds()) {
                check(styleId != null && filmStyles.containsKey(styleId), "样式不属于该档案：" + styleId);
                check(assigned.add(styleId), "一个样式只能分配给一个子档案：" + filmStyles.get(styleId));
            }
        }
        String beforeStatus = Objects.toString(copy.get("status"), COPY_AVAILABLE);
        List<Long> childFilmIds = new ArrayList<>();
        List<Long> childCopyIds = new ArrayList<>();
        List<Map<String, Object>> snapshot = new ArrayList<>();
        for (FilmCommands.SplitChild child : command.children()) {
            String childNo = numbers.generateBusinessNumberByType("PRINT_FILM", "FL-", "yyMM'-'", 4);
            String designSource = normalizeJson(child.designSource(), "设计图来源");
            jdbc.update("""
                INSERT INTO film(film_no,name,design_file_id,design_source_json,parent_film_id,status,create_by,create_time)
                VALUES(?,?,?,?,?,?,?,NOW(3))
                """, childNo, optionalText(child.name(), 200, "名称"), child.designFileId(), designSource,
                    filmId, STATUS_ACTIVE, user);
            long childFilmId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            childFilmIds.add(childFilmId);
            for (Long styleId : child.styleIds()) {
                jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", filmId, styleId);
                jdbc.update("""
                    INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    """, childFilmId, styleId, user);
            }
            String copyNo = numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4);
            jdbc.update("""
                INSERT INTO film_copy(copy_no,film_id,parent_copy_id,design_file_id,design_source_json,status,create_by,create_time)
                VALUES(?,?,?,?,?,?,?,NOW(3))
                """, copyNo, childFilmId, copyId, child.designFileId(), designSource, COPY_AVAILABLE, user);
            long childCopyId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            childCopyIds.add(childCopyId);
            for (Long styleId : child.styleIds())
                jdbc.update("""
                    INSERT INTO film_copy_style(copy_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                    ON DUPLICATE KEY UPDATE style_id=style_id
                    """, childCopyId, styleId, user);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("filmId", childFilmId);
            item.put("filmNo", childNo);
            item.put("copyId", childCopyId);
            item.put("copyNo", copyNo);
            item.put("styleIds", child.styleIds());
            item.put("designSource", designSource);
            snapshot.add(item);
        }
        jdbc.update("UPDATE film_copy SET status='REMAINING', lock_version=lock_version+1, update_by=?, update_time=NOW(3) WHERE copy_id=?",
                user, copyId);
        auditSplit(copyId, beforeStatus, childFilmIds, childCopyIds, snapshot, user);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("motherCopyId", copyId);
        result.put("motherStatus", "REMAINING");
        result.put("childFilmIds", childFilmIds);
        result.put("childCopyIds", childCopyIds);
        return result;
    }

    private void auditSplit(long copyId, String beforeStatus, List<Long> childFilmIds, List<Long> childCopyIds,
                            List<Map<String, Object>> snapshot, String user) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("childFilmIds", childFilmIds);
        detail.put("childCopyIds", childCopyIds);
        detail.put("children", snapshot);
        try {
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                    operator,description,result_snapshot,operate_time)
                VALUES('FILM_COPY',?,'splitFilm',?,'REMAINING',?,?,?,NOW(3))
                """, copyId, beforeStatus, user, "拆片生成子档案 " + childFilmIds.size() + " 个",
                    new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(detail));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("拆片履历格式异常", error);
        }
    }

    /** design_source_json 必须是合法 JSON 对象/数组或空。 */
    /** 样式关联菲林：按差异增删，不整表重写。 */
    private void syncStyleFilms(long styleId, List<Long> filmIds, String user) {
        java.util.LinkedHashSet<Long> target = new java.util.LinkedHashSet<>();
        for (Long filmId : filmIds) {
            if (filmId == null || filmId <= 0) continue;
            check(query.film(filmId) != null, "菲林不存在：" + filmId);
            target.add(filmId);
        }
        List<Long> current = query.filmIdsOfStyle(styleId);
        for (Long filmId : current)
            if (!target.contains(filmId)) {
                check(query.copyCoverageOfStyleInFilm(styleId, filmId) == 0,
                        "样式已被该菲林的实体片覆盖，不能从该菲林移除：" + filmId);
                jdbc.update("DELETE FROM film_style_rel WHERE style_id=? AND film_id=?", styleId, filmId);
            }
        for (Long filmId : target)
            jdbc.update("""
                INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                ON DUPLICATE KEY UPDATE style_id=style_id
                """, filmId, styleId, user);
    }

    /** 身份字段双向比较：null/空串与库中 null 等价；null 也按“清空”算变更。 */
    private static boolean changed(String incoming, Object current) {
        String next = incoming == null ? null : incoming.trim();
        if (next != null && next.isEmpty()) next = null;
        String prev = current == null ? null : current.toString();
        return !Objects.equals(next, prev);
    }

    private static boolean changed(Long incoming, Object current) {
        Long prev = current instanceof Number number ? number.longValue() : null;
        return !Objects.equals(incoming, prev);
    }

    private static boolean changed(Integer incoming, Object current) {
        Long next = incoming == null ? null : incoming.longValue();
        Long prev = current instanceof Number number ? number.longValue() : null;
        return !Objects.equals(next, prev);
    }

    private static String normalizeJson(String raw, String label) {
        if (raw == null || raw.isBlank()) return null;
        try {
            new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
            return raw.trim();
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, label + "不是合法 JSON");
        }
    }

    /** 设计图换图履历：旧/新附件 ID、操作者、时间；旧附件不删。 */
    private void recordDesignChange(long filmId, Long oldDesignFileId, Long newDesignFileId, String user) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("oldDesignFileId", oldDesignFileId);
        detail.put("newDesignFileId", newDesignFileId);
        try {
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                    operator,description,result_snapshot,operate_time)
                VALUES('FILM',?,'replaceDesign',?,?,?,NOW(3))
                """, filmId, user, "更换档案设计图", JSON.writeValueAsString(detail));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("设计图变更履历格式异常", error);
        }
    }

    /** 样式字段/状态/菲林关联变更留前后值（设计文档第 58 条）。 */
    private void recordStyleChange(long styleId, Map<String, Object> before, Map<String, Object> after,
                                   List<Long> beforeFilmIds, String user) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", after);
        detail.put("beforeFilmIds", beforeFilmIds);
        detail.put("afterFilmIds", query.filmIdsOfStyle(styleId));
        try {
            jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                    operator,description,result_snapshot,operate_time)
                VALUES('STYLE',?,'updateStyle',?,?,?,NOW(3))
                """, styleId, user, "样式字段/状态变更", JSON.writeValueAsString(detail));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("样式变更履历格式异常", error);
        }
    }

    private List<Long> attachStyles(long filmId, List<FilmCommands.StyleInput> inputs, String user) {
        List<Long> attached = new ArrayList<>();
        if (inputs == null) return attached;
        var statuses=styleDeletion.lockStatuses(inputs.stream().filter(Objects::nonNull).map(FilmCommands.StyleInput::styleId).filter(Objects::nonNull).distinct().toList());
        for (FilmCommands.StyleInput input : inputs) {
            if (input == null) continue;
            long styleId;
            if (input.styleId() != null) {
                String styleStatus = statuses.get(input.styleId());
                check(styleStatus != null, "样式不存在：" + input.styleId());
                check(!FilmEngineeringQuery.STYLE_DISABLED.equals(styleStatus),"停用样式不能用于新增档案关联："+input.styleId());
                styleId = input.styleId();
            } else {
                styleId = createStyleInternal(input, user);
            }
            jdbc.update("""
                INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                ON DUPLICATE KEY UPDATE style_id=style_id
                """, filmId, styleId, user);
            attached.add(styleId);
        }
        return attached;
    }

    private long createStyleInternal(FilmCommands.StyleInput input, String user) {
        String name = optionalText(input.name(), 200, "样式名称");
        check(name != null, "请填写样式名称");
        if (input.mesh() != null) check(input.mesh() > 0, "目数必须大于 0");
        String styleNo = numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4);
        jdbc.update("""
            INSERT INTO style(style_no,name,image_file_id,product_id,color_no,ink_no,ink_material_id,print_side,finish,mesh,status,create_by,create_time)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))
            """, styleNo, name, input.imageFileId(), input.productId(),
                optionalText(input.colorNo(), 100, "色号"), optionalText(input.inkNo(), 200, "油墨"), input.inkMaterialId(),
                optionalText(input.printSide(), 10, "印法"), optionalText(input.finish(), 100, "表面效果"),
                input.mesh(), STYLE_DRAFT, user);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 已被实体片覆盖的样式不允许从档案移除（79）。 */
    private void requireNoCopyCoverage(long styleId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=?", Integer.class, styleId);
        check(count == null || count == 0, "样式已被实体片覆盖，不能从档案移除");
    }

    private static List<FilmCommands.StyleInput> onlyNew(List<FilmCommands.StyleInput> inputs) {
        List<FilmCommands.StyleInput> news = new ArrayList<>();
        if (inputs == null) return news;
        for (FilmCommands.StyleInput input : inputs) if (input != null && input.styleId() == null) news.add(input);
        return news;
    }

    private static List<Long> distinct(List<Long> values) {
        LinkedHashSet<Long> set = new LinkedHashSet<>();
        for (Long value : values) {
            check(value != null && value > 0, "成员ID无效");
            set.add(value);
        }
        return new ArrayList<>(set);
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }
}
