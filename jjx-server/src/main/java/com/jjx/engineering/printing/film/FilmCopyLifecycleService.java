package com.jjx.engineering.printing.film;

import static com.jjx.engineering.printing.film.FilmLifecycleEnums.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.*;

/** 同一片身份贯穿申请到终态；业务变动、申请进度、追加履历同事务。 */
@Service
@RequiredArgsConstructor
public class FilmCopyLifecycleService {
    private final FilmQuery films;
    private final FilmStyleImpactRepository filmLocks;
    private final StyleDeletionRepository styleLocks;
    private final FilmCopyLifecycleRepository copies;
    private final FilmCopyLifecycleQuery query;
    private final FilmRequestRepository requests;
    private final MaintenanceAuditRepository audit;
    private final RedisSequenceService numbers;
    private final FilmVersionService versions;
    private final ISysAttachmentService attachments;
    private final EngineeringStorageLocationQuery storageLocations;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> issue(long filmId, FilmCommands.Issue input) {
        check(input != null, "缺少申请内容");
        return issue(filmId, null, input.quantity(), input.unit(), input.dueDate(), input.remark(),
                input.operationId(), null);
    }

    /** 出片（dev-20261207-005）：版本与所选样式同事务冻结，来源快照写入版本身份，绝不追最新。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> issueVersion(long filmId, long versionId, FilmCommands.IssueVersion input) {
        check(input != null, "缺少申请内容");
        // 重复出片防重（dev-20261208-160）：同档案同版本同色版已有可用底片时拦下，确需重出必须填原因
        List<Long> requested = orderedStyles(input.styleIds());
        boolean force = Boolean.TRUE.equals(input.force());
        String forceReason = input.forceReason() == null ? null : input.forceReason().trim();
        if (force) {
            check(forceReason != null && !forceReason.isBlank() && forceReason.length() <= 200,
                    "强制重复出片必须填写原因（200字内）");
        } else if (requested != null && !requested.isEmpty()) {
            String target = styleKey(requested);
            for (var row : query.availableCopiesWithStyles(filmId, versionId)) {
                if (target.equals(Objects.toString(row.get("styleIds"), ""))) {
                    throw new BusinessException(409, "已存在可用底片 " + Objects.toString(row.get("copyNo"), "")
                            + "（同版本、同色版）；确需重出请填写原因后强制出片");
                }
            }
        }
        String remark = input.remark();
        if (force && forceReason != null) {
            remark = (remark == null || remark.isBlank() ? "" : remark + "；") + "强制重复出片：" + forceReason;
        }
        return issue(filmId, versionId, input.quantity(), input.unit(), input.dueDate(), remark,
                input.operationId(), input.styleIds());
    }

    private static String styleKey(List<Long> styleIds) {
        var builder = new StringBuilder();
        for (Long styleId : styleIds) {
            if (builder.length() > 0) builder.append(',');
            builder.append(styleId);
        }
        return builder.toString();
    }

    private Map<String, Object> issue(long filmId, Long versionId, BigDecimal quantity, String unit,
                                      LocalDate dueDate, String remark, String operationId,
                                      List<Long> requestedStyles) {
        String user = user();
        check(
                quantity != null
                        && quantity.signum() > 0
                        && quantity.compareTo(BigDecimal.valueOf(5000)) <= 0
                        && quantity.stripTrailingZeros().scale() <= 0,
                "申请数量必须为1至5000的整数张");
        check(unit == null || "张".equals(unit.trim()), "按张管理的菲林片单位只能是张");
        optional(remark, 500, "说明");
        String operation = required(operationId, 64, "请求编号");
        List<Long> requested = versionId == null ? null : orderedStyles(requestedStyles);
        String hash = versionId == null
                ? hash("REQUEST", filmId, quantity.intValueExact(),
                        dueDate == null ? null : dueDate.toString(), remark)
                : hash("REQUEST_VERSION", filmId, versionId, quantity.intValueExact(),
                        dueDate == null ? null : dueDate.toString(), remark, requested);
        var previous = replay(operation, hash);
        if (previous != null) return previous;

        Map<String, Object> film;
        Object snapshot;
        Long designFileId;
        var styleIds = new TreeSet<Long>();
        if (versionId == null) {
            var filmIds = new TreeSet<>(films.selfAndDescendants(filmId));
            var links = films.issueStyleLinks(filmIds);
            for (var link : links) styleIds.add(link.styleId());
            // 与停用/换绑同序：样式主键升序 → 档案及关联。共享锁允许并行出片，阻止样式改写。
            // 不能先锁档案再等样式，否则会与停用的“样式 → 档案”形成死锁环。
            var statuses = styleLocks.lockStatuses(styleIds);
            filmLocks.lock(filmIds);
            previous = replay(operation, hash);
            if (previous != null) return previous;
            // 等待锁期间关联可能已换绑；不在持有档案锁时补锁新样式，明确拒绝后由调用方重试。
            if (!filmIds.equals(new TreeSet<>(films.selfAndDescendants(filmId)))
                    || !links.equals(films.issueStyleLinks(filmIds)))
                throw new BusinessException(409, "档案成员或样式关联已变化，请刷新后重新申请出片");
            film = films.film(filmId);
            check(film != null, "菲林档案不存在");
            check(!"DISABLED".equals(film.get("status")), "菲林档案已停用");
            check(film.get("designFileId") != null, "请先上传设计图");
            var parents = new HashSet<Long>();
            var linkedFilms = new HashSet<Long>();
            var members = films.issueMembers(filmIds);
            for (var member : members) {
                Long parent = number(member.get("parentId"));
                if (parent != null) parents.add(parent);
            }
            for (var link : links) linkedFilms.add(link.filmId());
            var emptyMembers = members.stream()
                    .filter(member -> !parents.contains(number(member.get("filmId")))
                            && !linkedFilms.contains(number(member.get("filmId"))))
                    .map(member -> Objects.toString(member.get("filmNo"), "") + " "
                            + Objects.toString(member.get("name"), ""))
                    .toList();
            check(emptyMembers.isEmpty(), "档案成员没有样式，不能申请出片：" + String.join("；", emptyMembers));
            check(!styleIds.isEmpty(), "档案没有样式，不能申请出片");
            var styles = films.issueStyles(styleIds);
            requireEnabledIssueStyles(styleIds, statuses, styles);
            snapshot = freeze(film, styles, "REQUEST");
            designFileId = number(film.get("designFileId"));
        } else {
            long productId = versions.productOf(versionId);
            var frozen = versions.freezeVersion(productId, versionId, requested);
            check(frozen.path("sourceFilm").isObject(), "该菲林版本未绑定来源档案，不能出片");
            check(frozen.path("sourceFilm").path("filmId").asLong() == filmId, "菲林版本不属于该档案");
            for (var style : frozen.path("styles")) styleIds.add(style.path("styleId").asLong());
            // 锁序：版本主档（freezeVersion 内锁）→ 样式 → 档案，与版本发布一致，避免与停用/换绑成环。
            var statuses = styleLocks.lockStatuses(styleIds);
            filmLocks.lock(List.of(filmId));
            previous = replay(operation, hash);
            if (previous != null) return previous;
            film = films.film(filmId);
            check(film != null, "菲林档案不存在");
            check(!"DISABLED".equals(film.get("status")), "菲林档案已停用");
            var styles = films.issueStyles(styleIds);
            requireEnabledIssueStyles(styleIds, statuses, styles);
            Long frozenDesign = frozen.path("sourceFilm").path("designFileId").isNumber()
                    ? frozen.path("sourceFilm").path("designFileId").asLong() : null;
            designFileId = frozenDesign != null && frozenDesign > 0
                    ? frozenDesign : number(film.get("designFileId"));
            check(designFileId != null, "请先上传设计图");
            snapshot = frozen;
        }

        long requestId = requests.create(
                filmId,
                numbers.generateBusinessNumberByType("PRINT_REQUEST", "BR-", "yyMM'-'", 4),
                quantity, dueDate, remark, user);
        var ids = new ArrayList<Long>();
        for (int index = 0; index < quantity.intValueExact(); index++) {
            long id = copies.create(
                    numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4),
                    filmId, requestId, null, designFileId, snapshot,
                    CopyStatus.REQUESTED, versionId, user);
            copies.cover(id, styleIds, user);
            audit.lifecycleEvent(id, Action.REQUEST.name(), Map.of(), state(id), "提交出片申请", user, operation);
            ids.add(id);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("requestId", requestId);
        result.put("requestNo", query.request(requestId).get("requestNo"));
        result.put("filmId", filmId);
        result.put("copyIds", ids);
        result.put("status", RequestStatus.PENDING.name());
        result.put("warnings", List.of());
        if (versionId != null) {
            result.put("filmVersionId", versionId);
            result.put("styles", new ArrayList<>(styleIds));
        }
        audit.lifecycleReceipt(requestId, Action.REQUEST.name(), user, operation, hash, result);
        return result;
    }

    /** 版本样式集合：去重、排序后作为幂等摘要与冻结请求，顺序不同不产生新申请。 */
    private static List<Long> orderedStyles(List<Long> raw) {
        check(raw != null && !raw.isEmpty() && raw.size() <= 100, "请选择1至100个样式");
        check(raw.stream().allMatch(id -> id != null && id > 0), "样式ID无效");
        var sorted = raw.stream().sorted().toList();
        check(new HashSet<>(sorted).size() == sorted.size(), "样式不能重复");
        return sorted;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> receive(long filmId, long requestId, FilmCommands.Receive input) {
        String user = user();
        check(
                input != null
                        && input.copies() != null
                        && !input.copies().isEmpty()
                        && input.copies().size() <= 500,
                "请勾选1至500张待回片");
        String operation = required(input.operationId(), 64, "请求编号");
        var ordered = new ArrayList<>(input.copies());
        for (var item : ordered)
            check(
                    item != null && item.copyId() != null && item.expectedRevision() != null,
                    "必须选择已有菲林片并携带版本");
        ordered.sort(Comparator.comparing(FilmCommands.CopyInput::copyId));
        check(
                ordered.stream().map(FilmCommands.CopyInput::copyId).distinct().count()
                        == ordered.size(),
                "回片记录重复");
        String hash = hash("RECEIVE", filmId, requestId, ordered);
        var request = requests.lock(requestId);
        check(request.filmId() == filmId, "申请与档案不一致");
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        for (var item : ordered) {
            optional(item.location(), 200, "位置");
            optional(item.size(), 100, "尺寸");
            optional(item.material(), 200, "材质");
            check(item.thicknessMm() == null || item.thicknessMm().signum() > 0, "厚度必须大于0");
            var locked = copies.lock(item.copyId());
            var before = locked.state();
            check(
                    Objects.equals(number(before.get("requestId")), requestId)
                            && Objects.equals(number(before.get("filmId")), filmId),
                    "菲林片不属于该申请或档案");
            version(before, item.expectedRevision());
            check(CopyStatus.REQUESTED.name().equals(before.get("status")), "只有申请中的片可以回片");
            check(
                    item.copyNo() == null
                            || item.copyNo().isBlank()
                            || item.copyNo().equals(before.get("copyNo")),
                    "片号已经确定，回片不能更换片号");
            JsonNode snapshot = DisableImpactSupport.parse(before.get("contentSnapshot"));
            if (snapshot == null) {
                filmLocks.lock(List.of(filmId));
                snapshot =
                        DisableImpactSupport.parse(
                                MaintenanceAuditRepository.json(
                                        freeze(filmId, "LEGACY_RECEIPT_CONFIRMATION")));
                copies.cover(item.copyId(), styleIds(snapshot), user);
            }
            copies.receive(locked, item, snapshot, user);
            audit.lifecycleEvent(
                    item.copyId(),
                    Action.RECEIVE.name(),
                    clean(before),
                    state(item.copyId()),
                    "确认实物回片"
                            + ("LEGACY_RECEIPT_CONFIRMATION"
                                            .equals(snapshot.path("origin").asText())
                                    ? "；历史申请缺原快照，本次核对后补拍"
                                    : ""),
                    user,
                    operation);
        }
        var result = progress(request, user);
        result.put("copyIds", ordered.stream().map(FilmCommands.CopyInput::copyId).toList());
        audit.lifecycleReceipt(requestId, Action.RECEIVE.name(), user, operation, hash, result);
        return result;
    }

    /**
     * 出片登记（dev-20261209-013）：纯登记动作，只把「待出片」推进到「待回片」；
     * 不驱动外部系统、不新建片、不产生可用底片。出片时间与操作人写维护履历。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> issueCopy(long id, FilmCommands.CopyIssue input) {
        String user = user();
        check(input != null && input.expectedRevision() != null, "缺少操作或版本");
        String operation = required(input.operationId(), 64, "请求编号");
        var locked = copies.lock(id);
        var before = locked.state();
        String hash = hash(Action.ISSUE.name(), id, input.expectedRevision());
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        version(before, input.expectedRevision());
        check(CopyStatus.REQUESTED.name().equals(before.get("status")),
                "只有待出片的底片可以登记出片");
        copies.transition(locked, CopyStatus.ISSUED, user);
        var result = state(id);
        audit.lifecycleEvent(id, Action.ISSUE.name(), clean(before), result,
                "登记出片（片子已做出来）", user, operation);
        audit.lifecycleReceipt("FILM_COPY_OP", id, Action.ISSUE.name(), user, operation, hash, result);
        return result;
    }

    /**
     * 单张回片登记（dev-20261209-013）：字段口径与 005 一致，片号保持申请时的身份；
     * 待回片 → 可用，回片时间与操作人写 film_copy.received_time 与维护履历。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> receiveCopy(long id, FilmCommands.CopyReceipt input) {
        String user = user();
        check(input != null && input.expectedRevision() != null, "缺少回片资料或版本");
        String operation = required(input.operationId(), 64, "请求编号");
        validateFilmPosition(input.locationId(), input.slotNo());
        Optional.ofNullable(input.size()).ifPresent(value -> optional(value, 100, "尺寸"));
        Optional.ofNullable(input.material()).ifPresent(value -> optional(value, 200, "材质"));
        check(input.thicknessMm() == null || (input.thicknessMm().signum() > 0
                && input.thicknessMm().stripTrailingZeros().scale() <= 3
                && input.thicknessMm().compareTo(new BigDecimal("9999999.999")) <= 0),
                "厚度须大于0，最多3位小数且不能超过9999999.999mm");
        // 锁序与 005 回片一致：先申请单后片，避免与按申请批回收片成环。
        Long requestId = query.requestId(id);
        FilmRequestRepository.Request request = requestId == null ? null : requests.lock(requestId);
        var locked = copies.lock(id);
        String hash = hash("RECEIPT", id, input.copyNo(), input.locationId(), input.slotNo(),
                input.size(), input.material(), input.thicknessMm(), input.expectedRevision());
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        var before = locked.state();
        version(before, input.expectedRevision());
        check(CopyStatus.ISSUED.name().equals(before.get("status")),
                "只有待回片的底片可以登记回片");
        check(input.copyNo() == null || input.copyNo().isBlank()
                        || input.copyNo().equals(before.get("copyNo")),
                "片号已经确定，回片不能更换片号");
        JsonNode snapshot = DisableImpactSupport.parse(before.get("contentSnapshot"));
        copies.receive(locked, input, snapshot, user);
        var result = state(id);
        audit.lifecycleEvent(id, Action.RECEIVE.name(), clean(before), result,
                "登记回片，转可用", user, operation);
        if (request != null) result.put("request", progress(request, user));
        audit.lifecycleReceipt(requestId == null ? "FILM_COPY_OP" : "FILM_REQUEST",
                requestId == null ? id : requestId, Action.RECEIVE.name(), user, operation, hash, result);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> action(long id, FilmCommands.CopyAction input) {
        String user = user();
        check(input != null && input.expectedRevision() != null, "缺少操作或版本");
        String operation = required(input.operationId(), 64, "请求编号"),
                reason = required(input.reason(), 300, "原因");
        Action action;
        try {
            action = Action.valueOf(input.action());
        } catch (Exception e) {
            throw new BusinessException("不支持的菲林片动作");
        }
        check(Set.of(Action.CANCEL, Action.ARCHIVE, Action.DESTROY).contains(action), "不支持的菲林片动作");
        Long requestId = query.requestId(id);
        FilmRequestRepository.Request request = requestId == null ? null : requests.lock(requestId);
        var locked = copies.lock(id);
        var before = locked.state();
        String hash = hash(action.name(), id, input.expectedRevision(), reason);
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        version(before, input.expectedRevision());
        CopyStatus status = CopyStatus.valueOf((String) before.get("status"));
        CopyStatus target;
        switch (action) {
            case CANCEL -> {
                check(status == CopyStatus.REQUESTED, "只有申请中的片可以取消");
                target = CopyStatus.CANCELLED;
            }
            case ARCHIVE -> {
                check(status.usable(), "只有可用或剩余可用的片可以封存");
                target = CopyStatus.ARCHIVED;
            }
            case DESTROY -> {
                check(status.physical() && status != CopyStatus.DESTROYED, "只有尚未销毁的实物片可以销毁");
                target = CopyStatus.DESTROYED;
            }
            default -> throw new BusinessException("不支持的菲林片动作");
        }
        copies.transition(locked, target, user);
        audit.lifecycleEvent(id, action.name(), clean(before), state(id), reason, user, operation);
        var result = new LinkedHashMap<String, Object>();
        result.put("copyId", id);
        result.put("status", target.name());
        if (request != null) result.put("request", progress(request, user));
        audit.lifecycleReceipt(
                requestId == null ? "FILM_COPY_OP" : "FILM_REQUEST",
                requestId == null ? id : requestId,
                action.name(),
                user,
                operation,
                hash,
                result);
        return result;
    }

    /** 写模型：只由菲林片聚合仓储单表更新四项资料，履历与回执同事务提交。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> updateMetadata(long id, FilmCommands.CopyMetadata input) {
        String user = user();
        check(input != null && input.expectedRevision() != null, "缺少资料或版本");
        String operation = required(input.operationId(), 64, "请求编号");
        String reason = required(input.reason(), 300, "修改原因");
        String location = input.location() == null ? null : input.location().trim();
        String size = input.size() == null ? null : input.size().trim();
        String material = input.material() == null ? null : input.material().trim();
        optional(location, 200, "位置");
        optional(size, 100, "尺寸");
        optional(material, 200, "材质");
        BigDecimal thickness = input.thicknessMm();
        check(thickness == null || (thickness.signum() > 0
                && thickness.stripTrailingZeros().scale() <= 3
                && thickness.compareTo(new BigDecimal("9999999.999")) <= 0),
                "厚度须大于0，最多3位小数且不能超过9999999.999mm");
        var command = new FilmCommands.CopyMetadata(location, size, material, thickness,
                input.expectedRevision(), reason, operation);
        var locked = copies.lock(id);
        String hash = hash(Action.UPDATE_INFO.name(), id, location, size, material, thickness,
                input.expectedRevision(), reason);
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        var before = locked.state();
        version(before, input.expectedRevision());
        check(locked.status().physical() && locked.status() != CopyStatus.DESTROYED,
                "只有已回片且未销毁的菲林片可以维护资料");
        copies.updateMetadata(locked, command, user);
        var result = state(id);
        audit.lifecycleEvent(id, Action.UPDATE_INFO.name(), clean(before), result, reason, user, operation);
        audit.lifecycleReceipt("FILM_COPY_OP", id, Action.UPDATE_INFO.name(), user,
                operation, hash, result);
        return result;
    }

    /**
     * 菲林回片位置（dev-20261216-031）：位置必填，且只能是 WH-FLM 的启用末级位；
     * 小格号 1-99 或空（空=整个大格）；同格同小格号允许多条菲林，不做占用校验。
     */
    private void validateFilmPosition(Long locationId, Integer slotNo) {
        check(locationId != null, "请选择菲林仓（WH-FLM）的末级库位");
        check(slotNo == null || (slotNo >= 1 && slotNo <= 99), "小格号须为 1-99 的整数，或留空");
        requireFilmLeaf(locationId);
    }

    /** 菲林库位只能是 WH-FLM 的启用末级位；上级停用/他仓/不存在同样拒绝。 */
    private void requireFilmLeaf(Long locationId) {
        Long filmWarehouseId = storageLocations.filmWarehouseId();
        var location = storageLocations.location(locationId);
        check(location != null, "库位不存在：" + locationId);
        check(Objects.equals(filmWarehouseId, location.warehouseId()),
                "只能选择菲林仓（WH-FLM）的库位：" + location.locationName());
        check(StorageLocationStatusEnum.NORMAL.getCode().equals(location.status()),
                "库位已停用：" + location.locationName());
        check(storageLocations.childrenCount(locationId) == 0,
                "请选择末级库位（格）：" + location.locationName());
        Long parentId = location.parentId();
        int depth = 0;
        while (parentId != null) {
            check(++depth <= 50, "库位层级异常：" + location.locationName());
            var parent = storageLocations.location(parentId);
            check(parent != null && Objects.equals(filmWarehouseId, parent.warehouseId()),
                    "库位上级不存在或不属于菲林仓：" + location.locationName());
            check(StorageLocationStatusEnum.NORMAL.getCode().equals(parent.status()),
                    "库位上级已停用：" + location.locationName());
            parentId = parent.parentId();
        }
    }

    /**
     * 子片换图（dev-20261209-003）：文件先经通用附件上传（bizType=film_copy、bizId=子片ID），
     * 这里只改子片自己的 design_file_id / design_source_json / 快照；旧附件保留并写维护履历。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> bindDesign(long id, FilmCommands.CopyDesign input) {
        check(input != null && input.attachmentId() != null && input.attachmentId() > 0, "请先上传子片图");
        String user = user();
        var locked = copies.lock(id);
        var before = query.copy(id);
        check(before != null, "菲林片不存在");
        if (input.expectedRevision() != null) version(before, input.expectedRevision());
        check(locked.status().usable(), "只有可用或剩余可用的片可以更换子片图");
        var file = attachments.getById(input.attachmentId());
        check(file != null && !Boolean.TRUE.equals(file.getDeleted()), "子片图附件不存在，请重新上传");
        check("film_copy".equals(file.getBizType()) && file.getBizId() != null && file.getBizId() == id,
                "子片图附件不属于该菲林片");
        requireCopyDesignImage(file);
        String designSource = input.designSource() == null ? null : input.designSource().trim();
        if (designSource != null && designSource.isEmpty()) designSource = null;
        if (designSource != null) {
            optional(designSource, 1000, "子片图来源");
            JsonNode source = DisableImpactSupport.parse(designSource);
            check(source != null && source.isObject(), "子片图来源格式不合法");
        }
        String reason = input.reason() == null ? null : input.reason().trim();
        if (reason != null && reason.isEmpty()) reason = null;
        optional(reason, 300, "换图原因");
        if (before.get("designFileId") != null) check(reason != null, "换图必须填写原因");

        JsonNode snapshot = DisableImpactSupport.parse(before.get("contentSnapshot"));
        ObjectNode frozen = snapshot != null && snapshot.isObject()
                ? (ObjectNode) snapshot.deepCopy()
                : (ObjectNode) DisableImpactSupport.parse("{}");
        frozen.put("designFileId", file.getId());
        if (designSource == null) frozen.remove("designSource");
        else frozen.set("designSource", DisableImpactSupport.parse(designSource));
        copies.bindCopyDesign(locked, file.getId(), designSource, frozen, user);

        var beforeState = new LinkedHashMap<String, Object>();
        beforeState.put("designFileId", before.get("designFileId"));
        beforeState.put("designSource", before.get("designSource"));
        var afterState = new LinkedHashMap<String, Object>();
        afterState.put("designFileId", file.getId());
        afterState.put("designSource", DisableImpactSupport.parse(designSource));
        String description = (before.get("designFileId") == null ? "上传子片图" : "更换子片图")
                + "：旧附件 " + (before.get("designFileId") == null ? "无" : "#" + before.get("designFileId"))
                + " → 新附件 #" + file.getId()
                + (reason == null ? "（未填原因）" : "；原因：" + reason);
        audit.object("FILM_COPY", id,
                before.get("designFileId") == null ? "DESIGN_UPLOAD" : "DESIGN_REPLACE",
                beforeState, afterState, description, user, null);
        return state(id);
    }

    /** 子片图只收 PNG/JPG/TIFF；尺寸/分辨率不阻断。 */
    private static void requireCopyDesignImage(com.jjx.system.domain.entity.SysAttachment file) {
        String name = Objects.toString(file.getFileName(), "").toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot + 1);
        check(Set.of("png", "jpg", "jpeg", "tif", "tiff").contains(extension),
                "子片图只接受 PNG/JPG/TIFF 图片");
        String type = Objects.toString(file.getFileType(), "").toLowerCase(Locale.ROOT);
        check(type.isEmpty() || type.startsWith("image/"), "子片图只接受图片文件");
    }

    /** 实物层拆分（dev-20261209-002）：不校验档案归属，拼版片（film_id 为空）同样可拆。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> split(long id, FilmCommands.Split input) {
        return splitPhysical(null, id, input);
    }

    /**
     * 兼容老入口 /films/{filmId}/copies/{copyId}/split：filmId 只参与幂等指纹，不再校验归属；
     * 子片不再自动建 film 档案，档案层（film / film_style_rel）保持不变。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> split(long filmId, long id, FilmCommands.Split input) {
        return splitPhysical(filmId, id, input);
    }

    private Map<String, Object> splitPhysical(Long filmId, long id, FilmCommands.Split input) {
        String user = user();
        check(
                input != null
                        && input.expectedRevision() != null
                        && input.children() != null
                        && !input.children().isEmpty()
                        && input.children().size() <= 50,
                "缺少拆片内容或版本（子片1至50张）");
        String operation = required(input.operationId(), 64, "请求编号");
        var locked = copies.lock(id);
        var before = locked.state();
        String hash = hash("SPLIT", filmId, id, input.expectedRevision(), input.children());
        var previous = replay(operation, hash);
        if (previous != null) return previous;
        version(before, input.expectedRevision());
        check(CopyStatus.valueOf((String) before.get("status")).usable(), "只有可用或剩余可用的片可以拆片");
        var covered = new LinkedHashSet<>(query.styleIds(id));
        check(!covered.isEmpty(), "母片没有覆盖色版，不能拆片");
        before.put("styleIds", new ArrayList<>(covered));

        var used = new HashSet<Long>();
        var images = new ArrayList<DataUrlImage>(input.children().size());
        for (int index = 0; index < input.children().size(); index++) {
            var child = input.children().get(index);
            check(child != null && child.styleIds() != null && !child.styleIds().isEmpty(),
                    "子片必须至少分配一个色版");
            optional(child.name(), 200, "子片名称");
            check(child.designFileId() == null || child.designFileId() > 0, "子片图附件ID无效");
            check(child.designFileId() == null || child.designImage() == null,
                    "子片图只能选择裁剪/上传或已有附件之一");
            check(child.designSource() == null || child.designFileId() != null || child.designImage() != null,
                    "子片图来源缺少图");
            if (child.designSource() != null) {
                optional(child.designSource(), 1000, "子片图来源");
                JsonNode source = DisableImpactSupport.parse(child.designSource());
                check(source != null && source.isObject(), "子片图来源格式不合法");
            }
            images.add(child.designImage() == null ? null : DataUrlImage.parse(child.designImage(), index));
            for (var style : child.styleIds())
                check(style != null && covered.contains(style) && used.add(style),
                        "拆片色版必须属于母片覆盖且不能重复分配");
        }

        JsonNode original = DisableImpactSupport.parse(before.get("contentSnapshot"));
        Long motherFilmId = number(before.get("filmId"));
        if (original == null && motherFilmId != null)
            original = DisableImpactSupport.parse(MaintenanceAuditRepository.json(
                    freeze(motherFilmId, "LEGACY_SPLIT_CONFIRMATION")));
        if (original == null)
            original = DisableImpactSupport.parse("{\"origin\":\"SPLIT\",\"styles\":[]}");
        check(original != null && original.isObject(), "母片内容快照格式不合法");

        var childIds = new ArrayList<Long>();
        Long motherVersion = number(before.get("filmVersionId"));
        var motherImposition = number(before.get("impositionId"));
        for (int index = 0; index < input.children().size(); index++) {
            var child = input.children().get(index);
            String childNo = numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4);
            long childId = copies.createSplitCopy(childNo, motherFilmId, motherImposition, id,
                    childSnapshot(original, id, child.styleIds(), null, null),
                    CopyStatus.AVAILABLE, motherVersion, user);
            Long designFileId = child.designFileId();
            if (designFileId == null && images.get(index) != null)
                designFileId = attachments.uploadAttachment(
                        images.get(index).multipart(childNo), "film_copy", childId, null);
            String designSource = designFileId == null ? null : child.designSource();
            if (designFileId != null)
                copies.bindSplitDesign(childId, designFileId, designSource,
                        childSnapshot(original, id, child.styleIds(), designFileId, designSource), user);
            copies.cover(childId, child.styleIds(), user);
            copies.removeCoverage(id, child.styleIds());
            audit.lifecycleEvent(
                    childId,
                    Action.SPLIT_IN.name(),
                    Map.of(),
                    state(childId),
                    "由母片 " + before.get("copyNo") + " 实物拆片生成",
                    user,
                    operation);
            childIds.add(childId);
        }
        var target = query.styleIds(id).isEmpty() ? CopyStatus.EXHAUSTED : CopyStatus.REMAINING;
        copies.transition(locked, target, user);
        var after = state(id);
        after.put("childCopyIds", childIds);
        audit.lifecycleEvent(
                id,
                Action.SPLIT.name(),
                clean(before),
                after,
                "拆片生成子片 " + childIds.size() + " 张",
                user,
                operation);
        var result = new LinkedHashMap<String, Object>();
        result.put("motherCopyId", id);
        result.put("motherStatus", target.name());
        result.put("childCopyIds", childIds);
        audit.lifecycleReceipt(
                "FILM_COPY_OP", id, Action.SPLIT.name(), user, operation, hash, result);
        return result;
    }

    /** 子片快照：沿用母片来源身份，只保留本子片覆盖行；子片图与来源写在快照和 film_copy 列上。 */
    private Object childSnapshot(JsonNode original, long motherCopyId, List<Long> styleIds,
                                 Long designFileId, String designSource) {
        ObjectNode frozen = (ObjectNode) original.deepCopy();
        frozen.put("origin", "SPLIT");
        frozen.put("parentCopyId", motherCopyId);
        if (designFileId == null) frozen.putNull("designFileId");
        else frozen.put("designFileId", designFileId);
        if (designSource == null) frozen.remove("designSource");
        else frozen.set("designSource", DisableImpactSupport.parse(designSource));
        filterCoverage(frozen, "lines", styleIds);
        filterCoverage(frozen, "styles", styleIds);
        return frozen;
    }

    private static void filterCoverage(ObjectNode frozen, String field, Collection<Long> styleIds) {
        if (!frozen.has(field)) return;
        ArrayNode keep = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        for (var row : frozen.path(field))
            if (styleIds.contains(row.path("styleId").asLong())) keep.add(row.deepCopy());
        frozen.set(field, keep);
    }

    /** 只接受图片 data URL（PNG/JPG/TIFF）；大小沿用通用附件上限。 */
    private record DataUrlImage(byte[] bytes, String contentType, String extension) {
        static DataUrlImage parse(String raw, int index) {
            String label = "第" + (index + 1) + "个子片图";
            check(raw != null && raw.startsWith("data:image/"), label + "格式不合法");
            int comma = raw.indexOf(',');
            int semicolon = raw.indexOf(';');
            check(comma > 0 && semicolon > 0 && semicolon < comma
                    && raw.substring(0, comma).toLowerCase(Locale.ROOT).endsWith(";base64"),
                    label + "必须是 base64 图片");
            String mime = raw.substring(5, semicolon).toLowerCase(Locale.ROOT);
            String extension = switch (mime) {
                case "image/png" -> "png";
                case "image/jpeg", "image/jpg" -> "jpg";
                case "image/tiff", "image/tif" -> "tiff";
                default -> null;
            };
            check(extension != null, label + "只接受 PNG/JPG/TIFF 图片");
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(raw.substring(comma + 1));
            } catch (IllegalArgumentException error) {
                throw new BusinessException(422, label + "不是有效的 base64 图片");
            }
            check(bytes.length > 0 && bytes.length <= 10 * 1024 * 1024,
                    label + "不能超过10MB");
            return new DataUrlImage(bytes, mime, extension);
        }

        MultipartFile multipart(String copyNo) {
            return new InMemoryMultipartFile(copyNo + "." + extension, contentType, bytes);
        }
    }

    private static final class InMemoryMultipartFile implements MultipartFile {
        private final String filename;
        private final String contentType;
        private final byte[] bytes;

        private InMemoryMultipartFile(String filename, String contentType, byte[] bytes) {
            this.filename = filename;
            this.contentType = contentType;
            this.bytes = bytes;
        }

        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return filename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return bytes.length == 0; }
        @Override public long getSize() { return bytes.length; }
        @Override public byte[] getBytes() { return bytes; }
        @Override public InputStream getInputStream() { return new java.io.ByteArrayInputStream(bytes); }
        @Override public void transferTo(File dest) throws IOException { Files.write(dest.toPath(), bytes); }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pending(long filmId, long requestId) {
        var request = query.request(requestId);
        check(request != null && Objects.equals(number(request.get("filmId")), filmId), "申请与档案不一致");
        var result = new LinkedHashMap<>(request);
        result.put(
                "copies",
                query.requestCopies(requestId).stream()
                        .filter(r -> CopyStatus.REQUESTED.name().equals(r.get("status")))
                        .map(this::clean)
                        .toList());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> timeline(long id) {
        var copy = query.copy(id);
        check(copy != null, "菲林片不存在");
        var result = clean(copy);
        result.put("styleIds", query.styleIds(id));
        result.put("children", query.children(id));
        var parent = number(copy.get("parentCopyId"));
        result.put("parent", parent == null ? null : clean(query.copy(parent)));
        var request = number(copy.get("requestId"));
        result.put("request", request == null ? null : query.request(request));
        result.put(
                "events",
                query.events(id).stream()
                        .map(
                                e -> {
                                    var row = new LinkedHashMap<>(e);
                                    row.put(
                                            "snapshot",
                                            DisableImpactSupport.parse(e.get("snapshot")));
                                    return row;
                                })
                        .toList());
        return result;
    }

    private Map<String, Object> progress(FilmRequestRepository.Request request, String user) {
        var rows = query.requestCopies(request.id());
        long
                pending =
                        rows.stream()
                                .filter(r -> CopyStatus.REQUESTED.name().equals(r.get("status"))
                                        || CopyStatus.ISSUED.name().equals(r.get("status")))
                                .count(),
                cancelled =
                        rows.stream()
                                .filter(r -> CopyStatus.CANCELLED.name().equals(r.get("status")))
                                .count();
        long received = rows.size() - pending - cancelled;
        check(rows.size() == request.quantity(), "申请张数与逐片记录数量不一致，请先核查历史数据");
        RequestStatus status =
                pending > 0
                        ? (received + cancelled > 0 ? RequestStatus.PARTIAL : RequestStatus.PENDING)
                        : received == 0
                                ? RequestStatus.CANCELLED
                                : cancelled > 0 ? RequestStatus.CLOSED : RequestStatus.DONE;
        requests.progress(request.id(), status, user);
        var result = new LinkedHashMap<String, Object>();
        result.put("requestId", request.id());
        result.put("status", status.name());
        result.put("requestedQuantity", request.quantity());
        result.put("receivedQuantity", received);
        result.put("pendingQuantity", pending);
        result.put("cancelledQuantity", cancelled);
        return result;
    }

    private Map<String, Object> freeze(long filmId, String origin) {
        var film = films.film(filmId);
        check(film != null, "菲林档案不存在");
        var styles = films.stylesOfFilms(films.selfAndDescendants(filmId));
        check(!styles.isEmpty(), "档案没有样式");
        return freeze(film, styles, origin);
    }

    private void requireEnabledIssueStyles(Set<Long> ids, Map<Long, String> statuses,
                                           List<Map<String, Object>> styles) {
        var byId = new LinkedHashMap<Long, Map<String, Object>>();
        for (var style : styles) byId.put(number(style.get("styleId")), style);
        var problems = new ArrayList<String>();
        for (long id : ids) {
            var style = byId.get(id);
            String status = statuses.get(id);
            if (style == null || status == null) {
                problems.add("样式 #" + id + "（关联失效，样式不存在）");
            } else if (!FilmEngineeringQuery.STYLE_ACTIVE.equals(status)) {
                String label = switch (status) {
                    case FilmEngineeringQuery.STYLE_DRAFT -> "草稿";
                    case FilmEngineeringQuery.STYLE_DISABLED -> "已停用";
                    case FilmEngineeringQuery.STYLE_VOID -> "已作废";
                    default -> "未知状态 " + status;
                };
                problems.add(Objects.toString(style.get("styleNo"), "#" + id) + " "
                        + Objects.toString(style.get("name"), "") + "（" + label + "）");
            }
        }
        check(problems.isEmpty(), "出片要求全部样式已启用：" + String.join("；", problems));
    }

    /** 历史回片/拆片也复用快照构造，但仅新申请校验当前启用状态。 */
    private Map<String, Object> freeze(Map<String, Object> film, List<Map<String, Object>> styles,
                                     String origin) {
        var frozen = new LinkedHashMap<String, Object>();
        frozen.put("origin", origin);
        frozen.put("filmId", film.get("filmId"));
        frozen.put("filmNo", film.get("filmNo"));
        frozen.put("designFileId", film.get("designFileId"));
        frozen.put(
                "styles",
                styles.stream()
                        .map(
                                style -> {
                                    var row = new LinkedHashMap<String, Object>();
                                    for (String field :
                                            List.of(
                                                    "styleId",
                                                    "styleNo",
                                                    "name",
                                                    "colorNo",
                                                    "printSide","printOptions",
                                                    "finish",
                                                    "mesh")) row.put(field, style.get(field));
                                    return row;
                                })
                        .toList());
        return frozen;
    }

    private Set<Long> styleIds(Object snapshot) {
        return styleIds(DisableImpactSupport.parse(MaintenanceAuditRepository.json(snapshot)));
    }

    private Set<Long> styleIds(JsonNode snapshot) {
        var ids = new LinkedHashSet<Long>();
        for (var style : snapshot.path("styles")) ids.add(style.path("styleId").asLong());
        return ids;
    }

    private Map<String, Object> state(long id) {
        var row = clean(query.copy(id));
        row.put("styleIds", query.styleIds(id));
        return row;
    }

    private Map<String, Object> clean(Map<String, Object> input) {
        if (input == null) return new LinkedHashMap<>();
        var row = new LinkedHashMap<>(input);
        row.put("contentSnapshot", DisableImpactSupport.parse(input.get("contentSnapshot")));
        // 子片图来源（dev-20261209-002）：母图附件ID + 裁剪区域 / 本地上传；无图时为空。
        row.put("designSource", DisableImpactSupport.parse(input.get("designSourceJson")));
        row.put("legacySnapshotMissing", input.get("contentSnapshot") == null);
        for (var key : new ArrayList<>(row.keySet()))
            if (row.get(key) instanceof java.time.temporal.TemporalAccessor
                    || row.get(key) instanceof java.util.Date)
                row.put(key, row.get(key).toString());
        return row;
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

    private static Long number(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }

    private static void version(Map<String, Object> row, Integer version) {
        if (version == null || ((Number) row.get("revision")).intValue() != version)
            throw new BusinessException(409, "菲林片已变化，请刷新");
    }

    private static String user() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private static String required(String input, int length, String label) {
        String value = input == null ? "" : input.trim();
        check(!value.isEmpty() && value.length() <= length, label + "必填且不能超过" + length + "字");
        return value;
    }

    private static void optional(String value, int length, String label) {
        check(value == null || value.length() <= length, label + "不能超过" + length + "字");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new BusinessException(422, message);
    }
}
