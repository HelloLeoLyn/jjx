package com.jjx.engineering.printing.film;

import static com.jjx.engineering.printing.film.FilmLifecycleEnums.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * 菲林拼版（任务码 dev-20261208-160）：拼版属实物层，行 = 产品色版行 + 来源版本 + 版面位置。
 * 按拼版出片时每行冻结自己的已发布版本；之后改色/升版不改写已出片（快照自包含，不追最新）。
 * 出片防重口径与单产品版本出片一致（dev-20261208-160）：同拼版同版本组合已有可用底片时拦截，确需重出须填原因。
 * 拼版图（dev-20261209-001）：每张拼版维护一张图，保存/出片按版式指纹重算比对；出片强制有图且一致，图写入 film_copy。
 */
@Service
@RequiredArgsConstructor
public class FilmImpositionService {
    static final String STATUS_ACTIVE = "ACTIVE";
    static final String STATUS_DISABLED = "DISABLED";
    static final String MODEL = "FILM_IMPOSITION";
    static final String BIZ_TYPE = "PRINT_IMPOSITION";
    private static final int MAX_LINES = 50;

    /** 拼版图状态（派生，不落库）：NONE=无图；STALE=图已绑定但当前版式与指纹不一致（待更新）；OK=可出片。 */
    enum DesignStatus { NONE, OK, STALE }

    private final FilmImpositionRepository impositions;
    private final FilmImpositionQuery query;
    private final FilmCopyLifecycleRepository copies;
    private final FilmVersionService versions;
    private final StyleDeletionRepository styleLocks;
    private final MaintenanceAuditRepository audit;
    private final RedisSequenceService numbers;
    private final ISysAttachmentService attachments;

    /** 拼版图业务来源（通用附件表 biz_type）；权限沿用 engineering:film:edit / view。 */
    static final String DESIGN_BIZ_TYPE = "film_imposition";

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> create(FilmImpositionCommands.Save input) {
        check(input != null, "缺少拼版内容");
        String user = user();
        String name = text(input.name(), 200, "拼版名称");
        String remark = text(input.remark(), 500, "说明");
        var lines = validatedLines(input.lines());
        long id = impositions.create(
                numbers.generateBusinessNumberByType("PRINT_IMPOSITION", "IM-", "yyMM'-'", 4),
                name, remark, user);
        impositions.replaceLines(id, lines, user);
        return detail(id);
    }

    /** 编辑拼版：整体替换行；已出片快照不受影响（快照自带行身份与版本号）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> update(long id, FilmImpositionCommands.Save input) {
        check(input != null && input.expectedRevision() != null, "缺少拼版内容或版本");
        String user = user();
        String name = text(input.name(), 200, "拼版名称");
        String remark = text(input.remark(), 500, "说明");
        var before = impositions.lock(id);
        revision(input.expectedRevision(), before.revision());
        var lines = validatedLines(input.lines());
        impositions.updateHeader(before, name, remark, user);
        impositions.replaceLines(id, lines, user);
        return detail(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> changeStatus(long id, FilmImpositionCommands.Status input) {
        check(input != null && input.expectedRevision() != null, "缺少状态或版本");
        String target = Objects.toString(input.target(), "").trim().toUpperCase(Locale.ROOT);
        check(Set.of(STATUS_ACTIVE, STATUS_DISABLED).contains(target), "拼版状态只接受 ACTIVE / DISABLED");
        String user = user();
        var before = impositions.lock(id);
        revision(input.expectedRevision(), before.revision());
        impositions.changeStatus(before, target, user);
        var result = new LinkedHashMap<String, Object>();
        result.put("impositionId", id);
        result.put("status", target);
        result.put("revision", before.revision() + 1);
        return result;
    }

    /**
     * 绑定/更换拼版图（dev-20261209-001）：文件已由通用附件上传（bizType=film_imposition、bizId=拼版ID）；
     * 绑定当刻把当前版式指纹写入 design_fingerprint，之后保存拼版或出片都按同一口径重算比对。
     * 换图只新增附件、不删除旧图，并在维护履历记录旧/新附件ID、操作人、时间与原因。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> bindDesign(long id, FilmImpositionCommands.Design input) {
        check(input != null && input.attachmentId() != null && input.attachmentId() > 0, "请先上传拼版图");
        String user = user();
        var before = impositions.lock(id);
        if (input.expectedRevision() != null) revision(input.expectedRevision(), before.revision());
        var rows = query.lines(id);
        check(!rows.isEmpty(), "拼版没有色版行，不能绑定拼版图");
        SysAttachment file = attachments.getById(input.attachmentId());
        check(file != null && !Boolean.TRUE.equals(file.getDeleted()), "拼版图附件不存在，请重新上传");
        check(DESIGN_BIZ_TYPE.equals(file.getBizType()) && file.getBizId() != null && file.getBizId() == id,
                "拼版图附件不属于该拼版");
        requireDesignImage(file);
        String fingerprint = designFingerprint(rows);
        String reason = text(input.reason(), 200, "换图原因");
        if (before.designFileId() != null) check(reason != null, "换图必须填写原因");
        impositions.bindDesign(before, file.getId(), fingerprint, user);

        var beforeState = new LinkedHashMap<String, Object>();
        beforeState.put("designFileId", before.designFileId());
        beforeState.put("designFingerprint", before.designFingerprint());
        var afterState = new LinkedHashMap<String, Object>();
        afterState.put("designFileId", file.getId());
        afterState.put("designFingerprint", fingerprint);
        String description = (before.designFileId() == null ? "上传拼版图" : "更换拼版图")
                + "：旧附件 " + (before.designFileId() == null ? "无" : "#" + before.designFileId())
                + " → 新附件 #" + file.getId()
                + (reason == null ? "（未填原因）" : "；原因：" + reason);
        audit.object("FILM_IMPOSITION", id,
                before.designFileId() == null ? "DESIGN_UPLOAD" : "DESIGN_REPLACE",
                beforeState, afterState, description, user, null);
        return detail(id);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> page(String keyword, String status, Long productId, Integer pageNum,
                                    Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        var pageResult = query.page(keyword, status, productId, size, (page - 1) * size);
        decorateDesign(pageResult);
        var result = new LinkedHashMap<>(pageResult);
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        var detail = query.detail(id);
        if (detail == null) throw new BusinessException(404, "拼版不存在");
        decorateDesign(detail, linesOf(detail));
        attachDesignMetadata(detail);
        return detail;
    }

    /**
     * 按拼版出片：一次生成 quantity 张 film_copy，每张覆盖拼版全部色版行（film_copy_style 仍为覆盖真源）。
     * 每行按自己的已发布版本冻结快照；同一 operationId 重复提交返回同一结果。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> issue(long impositionId, FilmImpositionCommands.Issue input) {
        check(input != null, "缺少出片内容");
        String user = user();
        check(input.quantity() != null
                        && input.quantity().signum() > 0
                        && input.quantity().compareTo(BigDecimal.valueOf(5000)) <= 0
                        && input.quantity().stripTrailingZeros().scale() <= 0,
                "出片数量必须为1至5000的整数张");
        check(input.unit() == null || "张".equals(input.unit().trim()), "按张管理的菲林片单位只能是张");
        String remark = text(input.remark(), 500, "说明");
        String operation = required(input.operationId(), 64, "请求编号");
        boolean force = Boolean.TRUE.equals(input.force());
        String forceReason = input.forceReason() == null ? null : input.forceReason().trim();
        if (force) check(forceReason != null && !forceReason.isBlank() && forceReason.length() <= 200,
                "强制重复出片必须填写原因（200字内）");
        if (force && forceReason != null)
            remark = (remark == null || remark.isBlank() ? "" : remark + "；") + "强制重复出片：" + forceReason;

        var imposition = impositions.lock(impositionId);
        check(STATUS_ACTIVE.equals(imposition.status()), "拼版已停用，不能出片");
        var rows = query.lines(impositionId);
        check(!rows.isEmpty(), "拼版没有色版行，不能出片");

        // 每行冻结自己的版本：按产品/版本分组，一次读一个版本；绝不追当前最新版本。
        var frozen = freezeLines(rows);
        var styleIds = new TreeSet<Long>();
        for (var line : frozen) styleIds.add(((Number) line.get("styleId")).longValue());
        String signature = signature(frozen);
        String hash = hash("IMPOSITION_ISSUE", impositionId, input.quantity().intValueExact(),
                input.dueDate() == null ? null : input.dueDate().toString(), remark, signature);
        var previous = replay(operation, hash);
        if (previous != null) return previous;

        var statuses = styleLocks.lockStatuses(styleIds);
        var again = replay(operation, hash);
        if (again != null) return again;
        requireIssueable(rows, statuses);

        // 出片强制校验拼版图（dev-20261209-001）：无图或图记录指纹与当前版式不一致直接 409，不允许用旧图出片。
        if (imposition.designFileId() == null)
            throw new BusinessException(409, "该拼版还没有上传拼版图，不能出片；请先上传拼版图（与当前版式一致）");
        String currentFingerprint = designFingerprint(rows);
        if (!currentFingerprint.equals(imposition.designFingerprint()))
            throw new BusinessException(409,
                    "拼版图与当前版式不一致（待更新），不能出片；请重新上传拼版图后再出片");

        if (!force) {
            String conflict = conflictCopy(impositionId, signature);
            check(conflict == null,
                    "已存在可用底片 " + Objects.toString(conflict, "") + "（同拼版、同版本组合）；确需重出请填写原因后强制出片");
        }

        Long designFileId = imposition.designFileId();
        var snapshot = snapshot(imposition, frozen, signature);
        var ids = new ArrayList<Long>();
        for (int index = 0; index < input.quantity().intValueExact(); index++) {
            long id = copies.createImpositionCopy(
                    numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4),
                    impositionId, designFileId, snapshot, CopyStatus.AVAILABLE, user);
            copies.cover(id, styleIds, user);
            var after = new LinkedHashMap<String, Object>();
            after.put("copyId", id);
            after.put("status", CopyStatus.AVAILABLE.name());
            after.put("impositionId", impositionId);
            after.put("impositionNo", imposition.no());
            audit.lifecycleEvent(id, Action.ISSUE_BY_IMPOSITION.name(), Map.of(), after,
                    "按拼版 " + imposition.no() + " 出片", user, operation);
            ids.add(id);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("impositionId", impositionId);
        result.put("impositionNo", imposition.no());
        result.put("copyIds", ids);
        result.put("quantity", ids.size());
        result.put("status", CopyStatus.AVAILABLE.name());
        result.put("styleCount", styleIds.size());
        result.put("productCount", frozen.stream()
                .map(line -> line.get("productId")).filter(Objects::nonNull).distinct().count());
        result.put("designFileId", designFileId);
        result.put("linesSignature", signature);
        audit.lifecycleReceipt("FILM_IMPOSITION", impositionId, "ISSUE", user, operation, hash, result);
        return result;
    }

    /**
     * 行校验与版本冻结：版本必须存在且非草稿，色版行必须属于该版本且处于启用态；
     * 锁序与单产品出片一致：先按产品/版本升序冻结版本主档，再锁色版行状态；位置只做范围/精度校验。
     */
    private List<FilmImpositionRepository.Line> validatedLines(List<FilmImpositionCommands.LineInput> raw) {
        check(raw != null && !raw.isEmpty() && raw.size() <= MAX_LINES,
                "请选择1至" + MAX_LINES + "个拼版色版行");
        var styleIds = new LinkedHashSet<Long>();
        var productOfVersion = new LinkedHashMap<Long, Long>();
        for (var line : raw) {
            check(line != null && line.styleId() != null && line.styleId() > 0
                    && line.filmVersionId() != null && line.filmVersionId() > 0, "拼版行缺少色版行或来源版本");
            check(styleIds.add(line.styleId()), "同一色版行不能重复加入拼版");
            productOfVersion.putIfAbsent(line.filmVersionId(), versions.productOf(line.filmVersionId()));
        }
        var ordered = new ArrayList<FilmImpositionCommands.LineInput>(raw);
        ordered.sort(Comparator.<FilmImpositionCommands.LineInput>comparingLong(
                        line -> productOfVersion.get(line.filmVersionId()))
                .thenComparingLong(FilmImpositionCommands.LineInput::filmVersionId)
                .thenComparingLong(FilmImpositionCommands.LineInput::styleId));
        var result = new ArrayList<FilmImpositionRepository.Line>();
        for (int index = 0; index < ordered.size(); index++) {
            var line = ordered.get(index);
            var frozen = versions.freezeVersion(productOfVersion.get(line.filmVersionId()),
                    line.filmVersionId(), List.of(line.styleId()));
            check(frozen.path("styles").size() == 1, "色版行不属于该来源版本：" + line.styleId());
            result.add(new FilmImpositionRepository.Line(
                    line.styleId(), line.filmVersionId(), frozen.path("versionNo").asInt(),
                    position(line.x(), "x"), position(line.y(), "y"),
                    rotation(line.rotation()), line.sortNo() == null ? index + 1 : line.sortNo()));
        }
        var statuses = styleLocks.lockStatuses(styleIds);
        for (var line : result) {
            String status = statuses.get(line.styleId());
            check(FilmEngineeringQuery.STYLE_ACTIVE.equals(status),
                    "只能把启用中的色版行加入拼版：" + line.styleId());
        }
        return result;
    }

    /** 出片时按行冻结：同一(产品,版本)只读一次版本，逐行取样式身份与档案来源。 */
    private List<Map<String, Object>> freezeLines(List<Map<String, Object>> rows) {
        var grouped = new LinkedHashMap<Long, List<Long>>();
        var productOfVersion = new LinkedHashMap<Long, Long>();
        for (var row : rows) {
            long versionId = ((Number) row.get("filmVersionId")).longValue();
            long productId = ((Number) row.get("productId")).longValue();
            productOfVersion.put(versionId, productId);
            grouped.computeIfAbsent(versionId, key -> new ArrayList<>())
                    .add(((Number) row.get("styleId")).longValue());
        }
        var frozenByVersion = new LinkedHashMap<Long, JsonNode>();
        // 锁序固定：按产品/版本升序冻结（版本主档锁），再锁样式（调用方随后执行），避免与发布/停用成环。
        var versionIds = new ArrayList<>(grouped.keySet());
        versionIds.sort(Comparator.<Long>comparingLong(versionId -> productOfVersion.get(versionId))
                .thenComparingLong(versionId -> versionId));
        for (long versionId : versionIds)
            frozenByVersion.put(versionId, versions.freezeVersion(
                    productOfVersion.get(versionId), versionId, grouped.get(versionId)));
        var result = new ArrayList<Map<String, Object>>(rows.size());
        for (var row : rows) {
            long versionId = ((Number) row.get("filmVersionId")).longValue();
            long styleId = ((Number) row.get("styleId")).longValue();
            var frozen = frozenByVersion.get(versionId);
            JsonNode style = null;
            for (var item : frozen.path("styles"))
                if (item.path("styleId").asLong() == styleId) style = item;
            check(style != null, "色版行不属于该来源版本：" + styleId);
            var sourceFilm = frozen.path("sourceFilm");
            var line = new LinkedHashMap<String, Object>();
            line.put("lineId", row.get("lineId"));
            for (String key : List.of("styleId", "styleNo", "name", "colorNo", "printSide","printOptions", "finish", "mesh"))
                line.put(key, style.path(key).isMissingNode() ? null : value(style.path(key)));
            line.put("inkColor", Objects.toString(line.get("colorNo"), ""));
            line.put("productId", row.get("productId"));
            line.put("productCode", row.get("productCode"));
            line.put("productName", row.get("productName"));
            line.put("masterId", frozen.path("masterId").asLong());
            line.put("filmVersionId", versionId);
            line.put("versionNo", frozen.path("versionNo").asInt());
            line.put("filmId", numberOrNull(sourceFilm.path("filmId")));
            line.put("filmNo", textOrNull(sourceFilm.path("filmNo")));
            line.put("designFileId", numberOrNull(sourceFilm.path("designFileId")));
            line.put("x", row.get("x"));
            line.put("y", row.get("y"));
            line.put("rotation", row.get("rotation"));
            line.put("sortNo", row.get("sortNo"));
            result.add(line);
        }
        return result;
    }

    /** 行身份签名：色版行 + 版本，排序后拼接；同一组合重复出片才判定为重复。 */
    private static String signature(List<Map<String, Object>> lines) {
        var parts = new ArrayList<String>();
        for (var line : lines)
            parts.add(line.get("styleId") + ":" + line.get("filmVersionId") + ":" + line.get("versionNo"));
        parts.sort(null);
        return String.join(",", parts);
    }

    /** 同拼版同版本组合已有可用底片时返回其片号；历史片快照不被当前拼版行影响。 */
    private String conflictCopy(long impositionId, String signature) {
        for (var row : query.usableCopies(impositionId)) {
            JsonNode snapshot = DisableImpactSupport.parse(row.get("contentSnapshot"));
            JsonNode stored = snapshot == null ? null : snapshot.get("linesSignature");
            if (stored != null && signature.equals(stored.asText()))
                return Objects.toString(row.get("copyNo"), "");
        }
        return null;
    }

    private void requireIssueable(List<Map<String, Object>> rows, Map<Long, String> statuses) {
        var problems = new ArrayList<String>();
        for (var row : rows) {
            long styleId = ((Number) row.get("styleId")).longValue();
            String status = statuses.get(styleId);
            if (!FilmEngineeringQuery.STYLE_ACTIVE.equals(status)) {
                String label = switch (Objects.toString(status, "")) {
                    case FilmEngineeringQuery.STYLE_DRAFT -> "草稿";
                    case FilmEngineeringQuery.STYLE_DISABLED -> "已停用";
                    case FilmEngineeringQuery.STYLE_VOID -> "已作废";
                    default -> "关联失效";
                };
                problems.add(Objects.toString(row.get("styleNo"), "#" + styleId) + " "
                        + Objects.toString(row.get("name"), "") + "（" + label + "）");
            }
        }
        check(problems.isEmpty(), "出片要求拼版全部色版行已启用：" + String.join("；", problems));
    }

    /** 拼版片快照：自包含行身份、来源版本与版面位置，后续改色/升版不得改写已出片。 */
    private Map<String, Object> snapshot(FilmImpositionRepository.Imposition imposition,
                                         List<Map<String, Object>> lines, String signature) {
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("model", MODEL);
        snapshot.put("schemaVersion", 1);
        snapshot.put("origin", "IMPOSITION");
        snapshot.put("impositionId", imposition.id());
        snapshot.put("impositionNo", imposition.no());
        snapshot.put("impositionName", imposition.name());
        snapshot.put("designFileId", imposition.designFileId());
        snapshot.put("linesSignature", signature);
        snapshot.put("lines", lines);
        return snapshot;
    }

    /** 列表页：一次取当页全部拼版的行，按指纹算「无图/待更新/已就绪」，不逐拼版查询。 */
    @SuppressWarnings("unchecked")
    private void decorateDesign(Map<String, Object> pageResult) {
        Object value = pageResult.get("records");
        if (!(value instanceof List<?> records) || records.isEmpty()) return;
        var rows = new ArrayList<Map<String, Object>>();
        for (Object item : records) if (item instanceof Map<?, ?> row) rows.add((Map<String, Object>) row);
        var ids = new ArrayList<Long>();
        for (var row : rows) ids.add(((Number) row.get("impositionId")).longValue());
        var byImposition = new LinkedHashMap<Long, List<Map<String, Object>>>();
        for (var line : query.layoutLines(ids))
            byImposition.computeIfAbsent(((Number) line.get("impositionId")).longValue(), key -> new ArrayList<>())
                    .add(line);
        for (var row : rows)
            decorateDesign(row, byImposition.getOrDefault(
                    ((Number) row.get("impositionId")).longValue(), List.of()));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> linesOf(Map<String, Object> detail) {
        Object value = detail.get("lines");
        return value instanceof List<?> ? (List<Map<String, Object>>) value : List.of();
    }

    /** 行/详情统一派生：无图优先；有图但已存指纹为空或与当前版式不一致 → 待更新。 */
    private static void decorateDesign(Map<String, Object> row, List<Map<String, Object>> lines) {
        String status = designStatus(row.get("designFileId"),
                row.get("designFingerprint") == null ? null : Objects.toString(row.get("designFingerprint")), lines);
        row.put("designStatus", status);
        row.put("designPendingUpdate", DesignStatus.STALE.name().equals(status));
    }

    static String designStatus(Object designFileId, String storedFingerprint, List<Map<String, Object>> lines) {
        if (!(designFileId instanceof Number number) || number.longValue() <= 0)
            return DesignStatus.NONE.name();
        if (storedFingerprint == null || storedFingerprint.isBlank())
            return DesignStatus.STALE.name();
        return storedFingerprint.equals(designFingerprint(lines))
                ? DesignStatus.OK.name() : DesignStatus.STALE.name();
    }

    /**
     * 版式指纹（唯一口径）：行色版 style_id + 各行版本 film_version_id + 位置 x/y + 旋转 rotation + 排序 sort_no。
     * 位置统一保留 2 位小数；按 (sort_no, style_id, film_version_id) 排序后 SHA-256，保存与出片共用。
     */
    static String designFingerprint(List<Map<String, Object>> lines) {
        var canonical = new ArrayList<Map<String, Object>>();
        for (var line : lines) {
            var item = new LinkedHashMap<String, Object>();
            item.put("styleId", longValue(line.get("styleId")));
            item.put("filmVersionId", longValue(line.get("filmVersionId")));
            item.put("x", decimalText(line.get("x")));
            item.put("y", decimalText(line.get("y")));
            item.put("rotation", intValue(line.get("rotation")));
            item.put("sortNo", intValue(line.get("sortNo")));
            canonical.add(item);
        }
        canonical.sort(Comparator.<Map<String, Object>>comparingLong(item -> longValue(item.get("sortNo")))
                .thenComparingLong(item -> longValue(item.get("styleId")))
                .thenComparingLong(item -> longValue(item.get("filmVersionId"))));
        return DisableImpactSupport.sha256(MaintenanceAuditRepository.json(canonical));
    }

    /** 只收图片（png/jpg/tiff）；尺寸/分辨率不阻断，文件大小沿用通用附件上限。 */
    private static void requireDesignImage(SysAttachment file) {
        String name = Objects.toString(file.getFileName(), "").toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1);
        check(Set.of("png", "jpg", "jpeg", "tif", "tiff").contains(extension),
                "拼版图只接受 PNG/JPG/TIFF 图片");
        String type = Objects.toString(file.getFileType(), "").toLowerCase(Locale.ROOT);
        check(type.isEmpty() || type.startsWith("image/"), "拼版图只接受图片文件");
    }

    /** 详情带出图片文件名/像素尺寸供提示；只按附件主键读一行，不参与列表。 */
    private void attachDesignMetadata(Map<String, Object> detail) {
        if (!(detail.get("designFileId") instanceof Number number) || number.longValue() <= 0) return;
        SysAttachment file = attachments.getById(number.longValue());
        if (file == null) return;
        detail.put("designName", file.getFileName());
        detail.put("designWidth", file.getImageWidth());
        detail.put("designHeight", file.getImageHeight());
        detail.put("designContentType", file.getFileType());
    }

    private static long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static int intValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    private static String decimalText(Object value) {
        if (value == null) return "0.00";
        try {
            return new BigDecimal(value.toString()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        } catch (NumberFormatException error) {
            throw new BusinessException("拼版行位置格式不正确");
        }
    }

    private static BigDecimal position(BigDecimal value, String label) {
        if (value == null) return BigDecimal.ZERO.setScale(2);
        check(value.abs().compareTo(BigDecimal.valueOf(100_000)) <= 0
                && value.stripTrailingZeros().scale() <= 2, "版面 " + label + " 位置超出范围或精度超过2位小数");
        return value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static int rotation(Integer value) {
        int rotation = value == null ? 0 : value;
        check(rotation == 0 || rotation == 90 || rotation == 180 || rotation == 270, "旋转角度只接受0/90/180/270");
        return rotation;
    }

    private Map<String, Object> replay(String operation, String hash) {
        var receipt = audit.receipt(operation);
        if (receipt == null) return null;
        if (!hash.equals(receipt.hash())) throw new BusinessException(409, "同一请求编号的内容不同");
        return receipt.result();
    }

    private static String hash(Object... values) {
        return DisableImpactSupport.sha256(MaintenanceAuditRepository.json(Arrays.asList(values)));
    }

    private static Object value(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return null;
        if (node.isNumber()) return node.numberValue();
        return node.asText();
    }

    private static Long numberOrNull(JsonNode node) {
        return node == null || !node.isNumber() || node.asLong() <= 0 ? null : node.asLong();
    }

    private static String textOrNull(JsonNode node) {
        return node == null || !node.isTextual() || node.asText().isBlank() ? null : node.asText();
    }

    private static String text(String input, int length, String label) {
        String value = input == null ? null : input.trim();
        check(value == null || value.length() <= length, label + "不能超过" + length + "字");
        return value == null || value.isEmpty() ? null : value;
    }

    /** 乐观锁：拼版编辑/启停必须带当前 revision，过期直接 409。 */
    private static void revision(Integer expected, int actual) {
        if (expected == null || expected != actual) throw new BusinessException(409, "拼版已变化，请刷新");
    }

    private static String required(String input, int length, String label) {
        String value = input == null ? "" : input.trim();
        check(!value.isEmpty() && value.length() <= length, label + "必填且不能超过" + length + "字");
        return value;
    }

    private static String user() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new BusinessException(422, message);
    }
}
