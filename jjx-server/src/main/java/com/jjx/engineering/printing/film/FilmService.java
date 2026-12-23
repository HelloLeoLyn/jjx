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
    @org.springframework.beans.factory.annotation.Autowired
    private FilmCopyLifecycleService copyLifecycle;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private FilmStyleNumberService styleNumbers;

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
        Map<Long, Integer> plateRefs = query.plateRefCountsByIds(ids);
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
            item.put("plateRefCount", plateRefs.getOrDefault(styleId, 0));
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

    /**
     * 路线手录印刷行的草稿样式；调用方的路线事务同时提交或回滚。
     * 任务码 dev-20261217-017：新建/草稿更新时一并写入 011 的印刷方式、印法工艺要求、目数与备注；
     * 已启用/停用/作废行仍不可从路线修改。
     */
    public Map<String, Object> ensureRouteDraftStyle(Long styleId, Long productId, String name,
                                                      String colorNo, String printSide, String printOptions,
                                                      String finish, Integer mesh, Integer expectedRevision) {
        check(productId != null && productId > 0, "手录印刷工序须关联产品，才能生成菲林样式");
        String styleName = optionalText(name, 200, "样式名称");
        check(styleName != null, "印刷工序名称不能为空");
        String color = optionalText(colorNo, 100, "色号");
        String side = optionalText(printSide, 10, "印刷方式");
        String options = FilmPrintOptions.normalize(printOptions);
        String remark = optionalText(finish, 100, "色版备注");
        check(mesh == null || mesh > 0, "目数必须大于 0");
        if (styleId == null || styleId <= 0) {
            return createStyle(new FilmCommands.StyleInput(null, styleName, color, null, side, remark,
                    mesh, null, productId, List.of(), null, null, null, null, options));
        }
        var locked = styleDeletion.lock(styleId);
        if (locked == null) throw new BusinessException(404, "手录菲林样式不存在，请刷新路线");
        var before = query.style(styleId);
        check(before.get("productId") instanceof Number product
                && product.longValue() == productId, "手录菲林样式与当前产品不一致");
        String beforeOptions = before.get("printOptions") == null ? null
                : FilmPrintOptions.normalize(before.get("printOptions").toString());
        boolean changed = changed(styleName, before.get("name"))
                || changed(color, before.get("colorNo"))
                || changed(side, before.get("printSide"))
                || changed(options, beforeOptions)
                || changed(remark, before.get("finish"))
                || changed(mesh == null ? null : mesh.longValue(), before.get("mesh"));
        if (changed) {
            check(STYLE_DRAFT.equals(locked.status()), "样式已启用或停用，请另建样式后再修改印刷内容");
            check(query.copyCoverageOfStyle(styleId) == 0
                    && query.plateRefCountOfStyle(styleId, Objects.toString(before.get("styleNo"), "")) == 0,
                    "样式已被实体片或网版引用，不能从工艺路线修改名称或色号");
            check(expectedRevision != null && expectedRevision == locked.revision(),
                    "菲林样式已变化，请刷新路线后重试");
            String user = requireUser();
            jdbc.update("UPDATE style SET name=?,color_no=?,print_side=?,print_options=?,finish=?,mesh=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE style_id=?",
                    styleName, color, side, options, remark, mesh, user, styleId);
            recordStyleChange(styleId, before, query.style(styleId), query.filmIdsOfStyle(styleId), user);
        }
        var result = new LinkedHashMap<>(query.style(styleId));
        result.put("filmIds", query.filmIdsOfStyle(styleId));
        return result;
    }

    /**
     * 路线未保存时先上传的临时图片，在路线保存创建色版草稿的同一事务内绑定：
     * 只接受当前用户上传、带 film-style 草稿引用的 TEMP 图片；绑定后写入正式 biz 归属并移除草稿引用。
     * 任务码 dev-20261222-004。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> bindRouteDraftImage(long styleId, long imageFileId, Long productId,
                                                    String draftKey) {
        String user = requireUser();
        Long loginId = SecurityUtils.getUserId();
        check(loginId != null, "无法确认当前操作人");
        String owner = String.valueOf(loginId);
        var styleRows = jdbc.queryForList(
                "SELECT style_id,style_no,product_id,status,image_file_id FROM style WHERE style_id=? FOR UPDATE",
                styleId);
        if (styleRows.isEmpty()) throw new BusinessException(404, "手录菲林样式不存在，请刷新路线");
        Map<String, Object> style = styleRows.getFirst();
        check(STYLE_DRAFT.equals(Objects.toString(style.get("status"), "")),
                "样式已启用或停用，不能从工艺路线绑定图片");
        check(style.get("product_id") instanceof Number styleProduct
                        && productId != null && styleProduct.longValue() == productId,
                "手录菲林样式与当前产品不一致");
        var files = jdbc.queryForList(
                "SELECT id,upload_state,upload_owner,file_type,deleted,biz_type,biz_id FROM sys_attachment"
                        + " WHERE id=? FOR UPDATE",
                imageFileId);
        if (files.isEmpty()) throw new BusinessException(422, "待绑定图片不存在，请重新上传");
        Map<String, Object> file = files.getFirst();
        Object deleted = file.get("deleted");
        boolean live = Boolean.FALSE.equals(deleted) || deleted instanceof Number number && number.intValue() == 0;
        check(live, "待绑定图片已删除，请重新上传");
        String state = Objects.toString(file.get("upload_state"), "");
        Object existingImage = style.get("image_file_id");
        if ("BOUND".equals(state) && "film-style".equals(Objects.toString(file.get("biz_type"), ""))
                && file.get("biz_id") instanceof Number biz && biz.longValue() == styleId
                && existingImage instanceof Number image && image.longValue() == imageFileId) {
            return styleDetail(styleId);
        }
        check("TEMP".equals(state), "待绑定图片已被其他业务使用，请重新上传");
        check(Objects.toString(file.get("file_type"), "").startsWith("image/"),
                "仅支持图片作为色版样式图片");
        check(owner.equals(Objects.toString(file.get("upload_owner"), "")),
                "只能绑定本人上传的待保存图片");
        var refs = jdbc.queryForList(
                "SELECT id,source_type,create_by,draft_key,product_id FROM sys_attachment_ref"
                        + " WHERE attachment_id=? AND ref_state='draft' AND deleted=0 FOR UPDATE",
                imageFileId);
        Map<String, Object> ref = null;
        String expectedKey = draftKey == null ? "" : draftKey.trim();
        for (var candidate : refs) {
            if (!"film-style".equals(Objects.toString(candidate.get("source_type"), ""))) continue;
            if (!owner.equals(Objects.toString(candidate.get("create_by"), ""))) continue;
            if (productId != null && candidate.get("product_id") instanceof Number refProduct
                    && refProduct.longValue() != productId) continue;
            if (!expectedKey.isEmpty() && !expectedKey.equals(Objects.toString(candidate.get("draft_key"), "")))
                continue;
            ref = candidate;
            break;
        }
        check(ref != null, "待保存图片的草稿记录不存在或不属于当前印刷行，请重新上传");
        long refId = ((Number) ref.get("id")).longValue();
        jdbc.update("UPDATE style SET image_file_id=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                + " WHERE style_id=?", imageFileId, user, styleId);
        jdbc.update("UPDATE sys_attachment SET upload_state='BOUND',biz_type='film-style',biz_id=?,expires_at=NULL"
                + " WHERE id=?", styleId, imageFileId);
        jdbc.update("UPDATE sys_attachment_ref SET deleted=1,deleted_by=?,deleted_at=NOW(),update_by=?,update_time=NOW()"
                + " WHERE id=? AND ref_state='draft' AND deleted=0", user, user, refId);
        return styleDetail(styleId);
    }

    /** 编辑前判定：列表不做逐行校验，点编辑时调一次。 */
    @Transactional(readOnly = true)
    public Map<String, Object> styleEditable(long styleId) {
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        String status = Objects.toString(style.get("status"), "");
        boolean active = STATUS_ACTIVE.equals(status);
        boolean disabled = FilmEngineeringQuery.STYLE_DISABLED.equals(status);
        boolean voided = FilmEngineeringQuery.STYLE_VOID.equals(status);
        boolean referenced = query.copyCoverageOfStyle(styleId) > 0
                || query.plateRefCountOfStyle(styleId, Objects.toString(style.get("styleNo"), "")) > 0;
        String reason = voided ? "色版行已作废，不可修改；请新建替代色版"
                : active ? "样式已启用，不可修改；请停用后另建"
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
        // 启用不再强制填写原因（dev-20261204-007）：留空时履历记「启用」，填了仍限 300 字。
        String reason=input.reason()==null?"":input.reason().trim();
        check(reason.length()<=300,"启用原因不超过300字");
        var locked = styleDeletion.lock(styleId);
        if (locked == null) throw new BusinessException(404, "样式不存在，请刷新列表");
        if (locked.revision() != input.expectedRevision()) throw new BusinessException(409, "样式已变化，请刷新后重试");
        if (FilmEngineeringQuery.STYLE_VOID.equals(locked.status()))
            throw new BusinessException(409, "色版行已作废，不可启用");
        if (STATUS_ACTIVE.equals(locked.status())) throw new BusinessException(409, "样式已启用");
        var issues = query.styleActivationIssues(styleId);
        if (!issues.isEmpty()) throw new BusinessException(422, "菲林样式不能启用：" + String.join("；", issues));
        styleDeletion.activateLocked(locked,reason.isEmpty()?"启用":reason,user);
        return Map.of("styleId",styleId,"status",STATUS_ACTIVE,"revision",input.expectedRevision()+1);
    }

    /**
     * 作废色版行（dev-20261208-122）：终态不可逆，只改 status 并写维护履历；
     * 已发布版本快照、film_style_current 指针、历史路线与底片/网版可用性一律不动。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> voidStyle(long styleId, FilmCommands.VoidStyle command) {
        String user = requireUser();
        check(command != null && command.expectedRevision() != null, "请刷新色版行版本");
        String reason = command.reason() == null ? "" : command.reason().trim();
        check(!reason.isEmpty(), "请填写作废原因");
        check(reason.length() <= 300, "作废原因不超过300字");
        var locked = styleDeletion.lock(styleId);
        if (locked == null) throw new BusinessException(404, "色版行不存在，请刷新列表");
        if (FilmEngineeringQuery.STYLE_VOID.equals(locked.status()))
            throw new BusinessException(409, "色版行已作废，不可重复作废");
        check(locked.revision() == command.expectedRevision(), "色版行已变化，请刷新后重试");
        styleDeletion.voidLocked(locked, reason, user);
        return Map.of("styleId", styleId, "status", FilmEngineeringQuery.STYLE_VOID,
                "revision", locked.revision() + 1);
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
        check(query.plateRefCountOfStyle(style.id(), style.styleNo()) == 0, "样式已被网版引用，不能删除");
        try {
            check(styleDeletion.delete(style) == 1, "样式已变化，请刷新后重试");
        } catch (org.springframework.dao.DataIntegrityViolationException error) {
            throw new BusinessException(422, "样式已被引用，不能删除，请刷新列表");
        }
        styleDeletion.recordDeletion(style, user);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> updateStyle(long styleId, FilmCommands.StyleInput input) {
        if (input.productId() == null) throw new BusinessException("样式必须关联产品");
        String user = requireUser();
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        check(!FilmEngineeringQuery.STYLE_VOID.equals(Objects.toString(style.get("status"), "")), "色版行已作废，不可编辑");
        check(!FilmEngineeringQuery.STYLE_DISABLED.equals(Objects.toString(style.get("status"), "")), "样式已停用，不可编辑；请重新启用或另建新样式");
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
                || query.plateRefCountOfStyle(styleId, Objects.toString(style.get("styleNo"), "")) > 0;
        boolean active = STATUS_ACTIVE.equals(Objects.toString(style.get("status"), ""));
        boolean imageChanged = (clearImage && style.get("imageFileId") != null)
                || (input.imageFileId() != null && !input.imageFileId().equals(
                        style.get("imageFileId") instanceof Number imageNumber ? imageNumber.longValue() : null));
        String printOptions = FilmPrintOptions.normalize(input.printOptions());
        boolean identityChanged = changed(name, style.get("name"))
                || changed(printOptions, FilmPrintOptions.normalize(Objects.toString(style.get("printOptions"), null)))
                || changed(input.colorNo(), style.get("colorNo"))
                || changed(input.inkNo(), style.get("inkNo"))
                || changed(input.inkMaterialId(), style.get("inkMaterialId"))
                || changed(input.printSide(), style.get("printSide"))
                || changed(input.finish(), style.get("finish"))
                || changed(input.mesh(), style.get("mesh"));
        if (active) check(!identityChanged, "样式已启用，不可修改；请停用后另建新样式");
        if (active) check(!imageChanged, "样式已启用，图片不可更换；请另建新样式");
        if (!active && referenced) check(!identityChanged, "样式已被实体片或网版引用，身份字段不可修改；请停用后另建新样式");
        // 启用后不允许退回草稿，只能停用并另建，避免绕过锁。
        check(!(active && STYLE_DRAFT.equals(Objects.toString(status, ""))), "启用后不能退回草稿，请停用后另建");
        jdbc.update("""
            UPDATE style SET name=?,
                   image_file_id=CASE WHEN ? THEN NULL ELSE COALESCE(?,image_file_id) END,
                   product_id=COALESCE(?,product_id),
                   color_no=?,ink_no=?,ink_material_id=COALESCE(?,ink_material_id),print_side=?,print_options=COALESCE(?,print_options),finish=?,mesh=?,status=COALESCE(?,status),
                   lock_version=lock_version+1, update_by=?,update_time=NOW(3) WHERE style_id=?
            """, name, clearImage, input.imageFileId(), input.productId(),
                optionalText(input.colorNo(), 100, "色号"), optionalText(input.inkNo(), 200, "油墨"),
                input.inkMaterialId(),
                optionalText(input.printSide(), 10, "印刷方式"), printOptions, optionalText(input.finish(), 100, "色版备注"),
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

    /**
     * 底片列表：单产品片与拼版片同表读取；拼版片 film_id 为空，档案与拼版号按本页ID分表IN回填。
     * impositionId 只用于追溯页按拼版取片，普通列表不传。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> copies(String keyword, String status, Long filmId, Long impositionId,
                                      Integer pageNum, Integer pageSize) {
        return copies(keyword, status, filmId, impositionId, null, pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> copies(String keyword, String status, Long filmId, Long impositionId,
                                      Long productId, Integer pageNum, Integer pageSize) {
        return copies(keyword, status, filmId, impositionId, productId, pageNum, pageSize, false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> copies(String keyword, String status, Long filmId, Long impositionId,
                                      Long productId, Integer pageNum, Integer pageSize, boolean usableOnly) {
        int page = pageNum == null || pageNum < 1 ? 1 : Math.min(pageNum, 1000000);
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        var filter = query.copyListFilter(keyword, status, filmId, impositionId, productId, usableOnly);
        List<Map<String, Object>> rows = query.copies(filter, size, (page - 1) * size);
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) ids.add(((Number) row.get("copyId")).longValue());
        Map<Long, List<Map<String, Object>>> covers = query.coversOfCopies(ids);
        List<Map<String, Object>> records = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            List<Map<String, Object>> styles = covers.get(((Number) row.get("copyId")).longValue());
            if (styles == null) styles = List.of();
            item.put("covers", styles);
            item.put("styleCount", styles.size());
            records.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", query.copyCountAll(filter));
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    /** 申请、回片与拆片统一交由逐片生命周期服务维护。 */
    public Map<String,Object> issue(long filmId,FilmCommands.Issue command){return copyLifecycle.issue(filmId,command);}
    /** 按菲林版本与所选样式出片；版本身份冻结进实体片来源（dev-20261207-005）。 */
    public Map<String,Object> issueVersion(long filmId,long versionId,FilmCommands.IssueVersion command){
        return copyLifecycle.issueVersion(filmId,versionId,command);}
    public Map<String,Object> receive(long filmId,long requestId,FilmCommands.Receive command){return copyLifecycle.receive(filmId,requestId,command);}
    public Map<String,Object> split(long filmId,long copyId,FilmCommands.Split command){return copyLifecycle.split(filmId,copyId,command);}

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
                check(FilmEngineeringQuery.bindable(styleStatus),"停用或作废样式不能用于新增档案关联："+input.styleId());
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
        if (input.productId() == null) throw new BusinessException("新建样式必须选择产品");
        String name = optionalText(input.name(), 200, "样式名称");
        check(name != null, "请填写样式名称");
        if (input.mesh() != null) check(input.mesh() > 0, "目数必须大于 0");
        String styleNo = styleNumbers == null
                ? numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4)
                : styleNumbers.next(input.productId());
        jdbc.update("""
            INSERT INTO style(style_no,name,image_file_id,product_id,color_no,ink_no,ink_material_id,print_side,print_options,finish,mesh,status,create_by,create_time)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))
            """, styleNo, name, input.imageFileId(), input.productId(),
                optionalText(input.colorNo(), 100, "色号"), optionalText(input.inkNo(), 200, "油墨"), input.inkMaterialId(),
                optionalText(input.printSide(), 10, "印刷方式"), FilmPrintOptions.normalize(input.printOptions()), optionalText(input.finish(), 100, "色版备注"),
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
