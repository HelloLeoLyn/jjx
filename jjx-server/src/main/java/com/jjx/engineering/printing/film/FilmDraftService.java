package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 菲林规范草稿（任务码 dev-20261208-137）：在 film_version 上复用 DRAFT 版本攒着改，
 * 加行/改行/作废行/改名/换设计图都只写草稿内容；只有定版发布才把草稿转 PUBLISHED、版本号 +1，
 * 并按行比对只更新内容变化行的 film_style_current 指针。已发布快照不改。
 */
@Service
@RequiredArgsConstructor
public class FilmDraftService {
    static final String BIZ_DESIGN = "print_film";
    static final String BIZ_STYLE_IMAGE = "film-style";

    private final FilmProductArchiveRepository archiveRepository;
    private final FilmVersionRepository versionRepository;
    private final FilmVersionQuery versionQuery;
    private final FilmVersionSnapshot snapshots;
    private final ISysAttachmentService attachments;
    private final RedisSequenceService numbers;
    private final FilmAffectedRouteQuery affectedRoutes;
    @Autowired(required = false)
    private FilmStyleCoPlateQuery coPlateQuery;
    /** 保存草稿时把未保存色版行的待定共版一同写入（dev-20261222-022）；可选注入兼容既有测试。 */
    @Autowired(required = false)
    private FilmStyleCoPlateService coPlateService;
    @Autowired(required = false)
    private FilmStyleNumberService styleNumbers;

    /** 打开编辑：已有草稿直接返回，否则按最新发布版复制一份 DRAFT（版本号先占下一位，放弃即删除）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> ensure(long productId) {
        String user = requireUser();
        FilmVersionModels.Master master = lockMaster(productId);
        return draftInfo(ensureLocked(master, user));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> read(long productId) {
        FilmVersionModels.Master master = versionRepository.master(productId, false);
        if (master == null) throw new BusinessException(404, "该产品还没有菲林规范");
        FilmVersionModels.Version draft = versionRepository.draft(master.masterId());
        if (draft == null) throw new BusinessException(404, "当前没有编辑中的草稿");
        return draftInfo(draft);
    }

    /** 整份草稿保存：表头与色版行一次性写入 DRAFT；行数可增可减，版本号不变。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> save(long productId, FilmCommands.DraftSave command, MultipartFile design,
                                    List<MultipartFile> images, List<Integer> imageSlots) {
        String user = requireUser();
        check(command != null, "缺少草稿内容");
        FilmVersionModels.Master master = lockMaster(productId);
        FilmVersionModels.Version draft = ensureLocked(master, user);
        FilmVersionModels.Version published = versionRepository.current(master.masterId());
        check(published != null, "该产品还没有已发布菲林版本");
        if (command.expectedRevision() == null || command.expectedRevision() != draft.revision())
            throw new BusinessException(409, "草稿已变化，请刷新后重试");

        ObjectNode draftContent = snapshots.parse(draft.contentSnapshot());
        ObjectNode publishedContent = snapshots.parse(published.contentSnapshot());
        Map<Long, JsonNode> draftStyles = snapshots.stylesById(draftContent);
        Map<Long, JsonNode> publishedStyles = snapshots.stylesById(publishedContent);
        Map<Integer, MultipartFile> rowImages = slotMap(command.styles() == null ? 0 : command.styles().size(),
                images, imageSlots);

        long filmId = filmId(draftContent);
        check(filmId > 0, "草稿缺少设计来源档案");
        Long designFileId = draftContent.path("sourceFilm").path("designFileId").isNumber()
                ? draftContent.path("sourceFilm").path("designFileId").asLong() : null;
        if (design != null && !design.isEmpty()) {
            long publishedDesign = publishedContent.path("sourceFilm").path("designFileId").asLong(0);
            if (designFileId != null && designFileId != publishedDesign) attachments.deleteAttachment(designFileId);
            designFileId = attachments.uploadAttachment(design, BIZ_DESIGN, filmId, null);
        } else if (command.designFileId() != null) {
            designFileId = command.designFileId();
        }
        if (designFileId != null) versionQuery.requireFile(designFileId, BIZ_DESIGN, filmId, false);

        ObjectNode next = draftContent.deepCopy();
        next.putArray("styles");
        Set<Long> kept = new LinkedHashSet<>();
        List<Long> rowStyleIds = new ArrayList<>();
        List<FilmCommands.DraftStyle> rows = command.styles() == null ? List.of() : command.styles();
        check(rows.size() <= 100, "色版行最多 100 行");
        for (int index = 0; index < rows.size(); index += 1) {
            FilmCommands.DraftStyle input = rows.get(index);
            check(input != null, "色版行不能为空");
            String name = required(input.name(), 200, "色版名称");
            String colorNo = required(input.colorNo(), 100, "色号");
            String inkNo = optional(input.inkNo(), 200, "油墨");
            String printSide = optional(input.printSide(), 10, "印刷方式");
            String printOptions = FilmPrintOptions.normalize(input.printOptions());
            String finish = optional(input.finish(), 100, "色版备注");
            check(input.mesh() == null || input.mesh() > 0, "目数必须大于 0");
            if (input.styleId() == null) {
                MultipartFile image = rowImages.get(index);
                check(image != null, "第 " + (index + 1) + " 行请上传色版图案");
                String styleNo = styleNumbers == null
                        ? numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4)
                        : styleNumbers.next(productId);
                long styleId = archiveRepository.createStyle(productId, styleNo, name, colorNo, inkNo,
                        printSide, finish, input.mesh(), user);
                rowStyleIds.add(styleId);
                long imageFileId = attachments.uploadAttachment(image, BIZ_STYLE_IMAGE, styleId, null);
                archiveRepository.link(filmId, styleId, user);
                snapshots.appendStyleRow(next, styleRow(styleId, styleNo, productId, name, colorNo, inkNo,
                        printSide, finish, input.mesh(), imageFileId, 0, printOptions));
                kept.add(styleId);
                continue;
            }
            long styleId = input.styleId();
            rowStyleIds.add(styleId);
            JsonNode base = draftStyles.get(styleId);
            Map<String, Object> orphan = null;
            if (base == null) {
                // 任务码 dev-20261217-017：接受本产品游离 DRAFT 色版行（路线手录草稿），
                // 校验产品/状态/不重复后纳入草稿快照；图片等仍按现有规则校验。
                orphan = versionQuery.styles(List.of(styleId)).stream().findFirst().orElse(null);
                check(orphan != null, "色版行不存在：" + styleId);
                check(orphan.get("productId") instanceof Number owner && owner.longValue() == productId,
                        "色版行不属于当前产品：" + styleId);
                check(FilmEngineeringQuery.STYLE_DRAFT.equals(Objects.toString(orphan.get("status"), null)),
                        "只有草稿色版行可以纳入草稿：" + styleId);
            }
            check(kept.add(styleId), "色版行不能重复：" + styleId);
            String styleNo = base != null ? base.path("styleNo").asText()
                    : Objects.toString(orphan.get("styleNo"), "");
            long imageFileId = base != null
                    ? (base.path("imageFileId").isNumber() ? base.path("imageFileId").asLong() : 0)
                    : (orphan.get("imageFileId") instanceof Number n ? n.longValue() : 0);
            MultipartFile replacement = rowImages.get(index);
            if (replacement != null) {
                long publishedImage = publishedStyles.containsKey(styleId)
                        && publishedStyles.get(styleId).path("imageFileId").isNumber()
                        ? publishedStyles.get(styleId).path("imageFileId").asLong() : 0;
                // 游离草稿行在定版前仍以 style 表原图为准，不能先删原图，避免放弃草稿后原行悬空。
                long styleImage = orphan == null ? publishedImage
                        : (orphan.get("imageFileId") instanceof Number n ? n.longValue() : 0);
                if (imageFileId > 0 && imageFileId != styleImage) attachments.deleteAttachment(imageFileId);
                imageFileId = attachments.uploadAttachment(replacement, BIZ_STYLE_IMAGE, styleId, null);
            }
            check(imageFileId > 0, "色版行缺少图案：" + styleNo);
            String basePrintOptions = base != null ? text(base, "printOptions")
                    : (orphan.get("printOptions") == null ? null : orphan.get("printOptions").toString());
            int revision = base != null ? base.path("revision").asInt(0)
                    : (orphan.get("revision") instanceof Number n ? n.intValue() : 0);
            snapshots.appendStyleRow(next, styleRow(styleId, styleNo, productId, name, colorNo, inkNo,
                    printSide, finish, input.mesh(), imageFileId, revision,
                    printOptions == null ? basePrintOptions : printOptions));
        }

        // 草稿里被删掉的行：本次草稿新建的直接清掉；已发布过的保留 style，定版时再置 VOID。
        // 游离草稿行（如路线生成的草稿色版）被移出草稿时只从快照移除，保留 style 行，路线绑定继续有效。
        Set<Long> linkedStyles = new LinkedHashSet<>(versionQuery.linkedStyles(filmId));
        for (Map.Entry<Long, JsonNode> entry : draftStyles.entrySet()) {
            long styleId = entry.getKey();
            if (kept.contains(styleId)) continue;
            if (!publishedStyles.containsKey(styleId)) {
                long imageFileId = entry.getValue().path("imageFileId").asLong(0);
                if (linkedStyles.contains(styleId)) {
                    if (imageFileId > 0) attachments.deleteAttachment(imageFileId);
                    archiveRepository.unlink(filmId, styleId);
                    archiveRepository.deleteDraftStyle(styleId);
                } else {
                    Map<String, Object> existing = archiveRepository.style(styleId);
                    long styleImage = existing != null && existing.get("imageFileId") instanceof Number n
                            ? n.longValue() : 0;
                    if (imageFileId > 0 && imageFileId != styleImage) attachments.deleteAttachment(imageFileId);
                }
            }
        }

        applyPendingCoPlate(rows, rowStyleIds);
        String filmName = command.filmName() == null ? null : optionalText(command.filmName(), 200, "菲林名称");
        snapshots.header(next, filmName, designFileId);
        refreshStyleNos(next);
        check(versionRepository.updateDraft(draft, next.toString(), user) == 1, "草稿已变化，请刷新后重试");
        FilmVersionModels.Version saved = versionRepository.version(draft.versionId());
        check(saved != null, "草稿保存失败");
        return draftInfo(saved);
    }

    /**
     * 工作台发布预检（任务码 dev-20261223-007）：只读，不写草稿/主数据。
     * 与 publish 使用同一套必要条件；返回 blockers 与新增/修改/移除摘要，前端只据此决定按钮可见性。
     */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> publishPrecheck(long productId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", productId);
        List<String> blockers = new ArrayList<>();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("added", List.of());
        summary.put("changed", List.of());
        summary.put("removed", List.of());
        summary.put("skippedVoid", List.of());
        result.put("summary", summary);
        result.put("blockers", blockers);
        FilmVersionModels.Master master = versionRepository.master(productId, false);
        FilmVersionModels.Version draft = master == null ? null : versionRepository.draft(master.masterId());
        if (draft == null) {
            result.put("draftVersionId", null);
            result.put("draftVersionNo", null);
            result.put("revision", null);
            result.put("publishable", false);
            blockers.add("当前没有可发布的草稿");
            return result;
        }
        result.put("draftVersionId", draft.versionId());
        result.put("draftVersionNo", draft.versionNo());
        result.put("revision", draft.revision());
        result.put("publishable", false);
        FilmVersionModels.Version published = versionRepository.current(master.masterId());
        if (published == null) blockers.add("该产品还没有已发布菲林版本");
        ObjectNode content = snapshots.parse(draft.contentSnapshot());
        refreshStyleNos(content);
        if (content.path("productId").asLong() != productId) blockers.add("草稿产品身份不一致");
        long filmId = filmId(content);
        if (filmId <= 0) blockers.add("草稿缺少设计来源档案");
        if (filmId > 0) {
            Long designFileId = content.path("sourceFilm").path("designFileId").isNumber()
                    ? content.path("sourceFilm").path("designFileId").asLong() : null;
            if (designFileId != null) {
                try {
                    versionQuery.requireFile(designFileId, BIZ_DESIGN, filmId, false);
                } catch (BusinessException error) {
                    blockers.add("设计图资料不完整：" + error.getMessage());
                }
            }
        }
        Map<Long, JsonNode> draftStyles = snapshots.stylesById(content);
        Map<Long, JsonNode> publishedStyles = published == null ? Map.of()
                : snapshots.stylesById(snapshots.parse(published.contentSnapshot()));
        List<Long> draftIds = new ArrayList<>(draftStyles.keySet());
        Map<Long, Map<String, Object>> styleRows = new LinkedHashMap<>();
        if (!draftIds.isEmpty()) {
            for (Map<String, Object> style : versionQuery.styles(draftIds)) {
                styleRows.put(((Number) style.get("styleId")).longValue(), style);
            }
        }
        Map<Long, JsonNode> activeDraft = new LinkedHashMap<>();
        List<String> skippedVoid = new ArrayList<>();
        for (Map.Entry<Long, JsonNode> entry : draftStyles.entrySet()) {
            long styleId = entry.getKey();
            JsonNode row = entry.getValue();
            String styleNo = row.path("styleNo").asText("");
            Map<String, Object> style = styleRows.get(styleId);
            if (style == null) {
                blockers.add("色版行不存在：" + styleId);
                continue;
            }
            String status = Objects.toString(style.get("status"), null);
            if (FilmEngineeringQuery.STYLE_VOID.equals(status)) {
                skippedVoid.add(styleNo.isBlank() ? "#" + styleId : styleNo);
                continue;
            }
            activeDraft.put(styleId, row);
            if (!(style.get("productId") instanceof Number owner) || owner.longValue() != productId) {
                blockers.add("色版行不属于当前产品：" + (styleNo.isBlank() ? "#" + styleId : styleNo));
                continue;
            }
            if (!FilmEngineeringQuery.STYLE_DRAFT.equals(status) && !FilmEngineeringQuery.STYLE_ACTIVE.equals(status)) {
                continue;
            }
            int snapshotRevision = row.path("revision").asInt(0);
            int styleRevision = style.get("revision") instanceof Number number ? number.intValue() : 0;
            if (snapshotRevision != styleRevision) {
                blockers.add("色版行已被其他操作修改，请重新打开草稿：" + (styleNo.isBlank() ? "#" + styleId : styleNo));
                continue;
            }
            if (!row.path("imageFileId").isNumber()) {
                blockers.add("色版行缺少图案：" + (styleNo.isBlank() ? "#" + styleId : styleNo));
                continue;
            }
            try {
                versionQuery.requireFile(row.path("imageFileId").asLong(), BIZ_STYLE_IMAGE, styleId, true);
            } catch (BusinessException error) {
                blockers.add("色版行图案不完整：" + (styleNo.isBlank() ? "#" + styleId : styleNo) + "（" + error.getMessage() + "）");
            }
        }
        if (activeDraft.isEmpty()) blockers.add("至少保留一个色版行才能定版");
        if (!blockers.isEmpty()) {
            result.put("summary", summary);
            return result;
        }
        List<String> added = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        for (Map.Entry<Long, JsonNode> entry : activeDraft.entrySet()) {
            long styleId = entry.getKey();
            JsonNode row = entry.getValue();
            String styleNo = row.path("styleNo").asText("");
            if (styleNo.isBlank()) styleNo = "#" + styleId;
            JsonNode before = publishedStyles.get(styleId);
            if (before == null) added.add(styleNo);
            else if (!snapshots.sameStyle(before, row)) changed.add(styleNo);
        }
        for (Map.Entry<Long, JsonNode> entry : publishedStyles.entrySet()) {
            if (activeDraft.containsKey(entry.getKey())) continue;
            String styleNo = entry.getValue().path("styleNo").asText("");
            removed.add(styleNo.isBlank() ? "#" + entry.getKey() : styleNo);
        }
        summary.put("added", added);
        summary.put("changed", changed);
        summary.put("removed", removed);
        summary.put("skippedVoid", skippedVoid);
        result.put("summary", summary);
        result.put("publishable", true);
        return result;
    }

    /** 定版发布：草稿转 PUBLISHED，版本号 +1，并把草稿内容写回 style/film 主数据与行级指针。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> publish(long productId, FilmCommands.DraftPublish command) {
        String user = requireUser();
        check(command != null && command.expectedRevision() != null, "请刷新草稿后重试");
        FilmVersionModels.Master master = lockMaster(productId);
        FilmVersionModels.Version draft = versionRepository.draft(master.masterId());
        if (draft == null) throw new BusinessException(409, "当前没有可发布的草稿");
        if (command.expectedRevision() != draft.revision())
            throw new BusinessException(409, "草稿已变化，请刷新后重试");
        FilmVersionModels.Version published = versionRepository.current(master.masterId());
        check(published != null, "该产品还没有已发布菲林版本");

        ObjectNode content = snapshots.parse(draft.contentSnapshot());
        boolean contentChanged = refreshStyleNos(content);
        ObjectNode previous = snapshots.parse(published.contentSnapshot());
        Map<Long, JsonNode> draftStyles = snapshots.stylesById(content);
        Map<Long, JsonNode> publishedStyles = snapshots.stylesById(previous);
        check(content.path("productId").asLong() == productId, "草稿产品身份不一致");

        Set<Long> styleIds = new LinkedHashSet<>(draftStyles.keySet());
        styleIds.addAll(publishedStyles.keySet());
        Map<Long, String> statuses = styleStatuses(styleIds);

        // 编辑期间被作废的行：发布前自动剔除并落回草稿快照；已作废行不重复置终态，历史指针与关联不动。
        List<Long> skipped = new ArrayList<>();
        for (Long styleId : new ArrayList<>(draftStyles.keySet())) {
            if (!FilmEngineeringQuery.STYLE_VOID.equals(statuses.get(styleId))) continue;
            snapshots.removeStyle(content, styleId);
            draftStyles.remove(styleId);
            publishedStyles.remove(styleId);
            skipped.add(styleId);
        }
        if (!skipped.isEmpty()) contentChanged = true;
        if (contentChanged) {
            check(versionRepository.updateDraft(draft, content.toString(), user) == 1, "草稿已变化，请刷新后重试");
        }
        check(!draftStyles.isEmpty(), "至少保留一个色版行才能定版");
        long filmId = filmId(content);
        check(filmId > 0, "草稿缺少设计来源档案");

        Set<Long> linkedStyles = new LinkedHashSet<>(versionQuery.linkedStyles(filmId));
        for (Map.Entry<Long, JsonNode> entry : draftStyles.entrySet()) {
            long styleId = entry.getKey();
            JsonNode row = entry.getValue();
            Map<String, Object> style = versionQuery.styles(List.of(styleId)).stream().findFirst().orElse(null);
            check(style != null, "色版行不存在：" + styleId);
            check(style.get("productId") instanceof Number owner && owner.longValue() == productId,
                    "色版行不属于当前产品：" + styleId);
            String status = Objects.toString(style.get("status"), null);
            // 发布校验只对草稿/启用状态的行生效；停用等状态沿用原行，不重校验，也不回写成启用。
            if (!FilmEngineeringQuery.STYLE_DRAFT.equals(status) && !FilmEngineeringQuery.STYLE_ACTIVE.equals(status)) continue;
            int snapshotRevision = row.path("revision").asInt(0);
            int styleRevision = style.get("revision") instanceof Number number ? number.intValue() : 0;
            if (snapshotRevision != styleRevision) {
                throw new BusinessException(409, "色版行已被其他操作修改，请重新打开草稿：" + styleId);
            }
            check(row.path("imageFileId").isNumber(), "色版行缺少图案：" + styleId);
            versionQuery.requireFile(row.path("imageFileId").asLong(), BIZ_STYLE_IMAGE, styleId, true);
            versionRepository.applyStyle(styleId, text(row, "name"), text(row, "colorNo"), text(row, "inkNo"),
                    text(row, "printSide"), text(row, "finish"), number(row, "mesh"),
                    row.path("imageFileId").asLong(), user);
            versionRepository.applyPrintOptions(styleId, FilmPrintOptions.normalize(text(row, "printOptions")));
            // 纳入的游离草稿行在定版时补档案-样式关联，历史发布行已在关联中不重复写。
            if (linkedStyles.add(styleId)) archiveRepository.link(filmId, styleId, user);
        }
        Long designFileId = content.path("sourceFilm").path("designFileId").isNumber()
                ? content.path("sourceFilm").path("designFileId").asLong() : null;
        if (designFileId != null) versionQuery.requireFile(designFileId, BIZ_DESIGN, filmId, false);
        versionRepository.updateFilmHeader(filmId, text(content.path("sourceFilm"), "filmName"), designFileId, user);

        List<Long> voided = new ArrayList<>();
        for (Long styleId : publishedStyles.keySet()) {
            if (draftStyles.containsKey(styleId)) continue;
            // 已被外部作废的行保留历史指针与关联（dev-20261208-122 口径），这里不再重复置终态。
            if (FilmEngineeringQuery.STYLE_VOID.equals(statuses.get(styleId))) continue;
            voided.add(styleId);
            versionRepository.voidStyle(styleId, user);
            versionRepository.deletePointer(master.masterId(), styleId);
            archiveRepository.unlink(filmId, styleId);
        }

        versionRepository.publish(draft, user);
        Map<Long, Long> pointers = versionRepository.stylePointers(master.masterId());
        Map<Long, Long> targets = new LinkedHashMap<>();
        List<Long> changedStyleIds = new ArrayList<>();
        int changed = 0;
        for (Map.Entry<Long, JsonNode> entry : draftStyles.entrySet()) {
            long styleId = entry.getKey();
            JsonNode beforeRow = publishedStyles.get(styleId);
            boolean unchanged = beforeRow != null && snapshots.sameStyle(beforeRow, entry.getValue());
            if (!unchanged) {
                changed += 1;
                changedStyleIds.add(styleId);
            }
            targets.put(styleId, unchanged
                    ? pointers.getOrDefault(styleId, published.versionId()) : draft.versionId());
        }
        versionRepository.pointStyles(master.masterId(), targets, user);
        versionRepository.touched(master, user);
        FilmVersionModels.Version result = versionRepository.version(draft.versionId());
        check(result != null, "定版发布失败");

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productId", productId);
        data.put("masterId", master.masterId());
        data.put("versionId", result.versionId());
        data.put("versionNo", result.versionNo());
        data.put("status", result.status().name());
        data.put("styleCount", draftStyles.size());
        data.put("changedRowCount", changed);
        data.put("voidedRowCount", voided.size());
        data.put("skippedVoidCount", skipped.size());
        List<Long> affectedStyleIds = new ArrayList<>(changedStyleIds);
        affectedStyleIds.addAll(voided);
        data.put("affectedRoutes", affectedRoutes.byStyleIds(affectedStyleIds));
        return data;
    }

    /** 放弃草稿：删除草稿版本与本次新建/换图的附件、色版行；已发布版本与指针一律不动。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> discard(long productId) {
        FilmVersionModels.Master master = lockMaster(productId);
        FilmVersionModels.Version draft = versionRepository.draft(master.masterId());
        if (draft == null) throw new BusinessException(404, "当前没有编辑中的草稿");
        FilmVersionModels.Version published = versionRepository.current(master.masterId());
        ObjectNode draftContent = snapshots.parse(draft.contentSnapshot());
        ObjectNode publishedContent = published == null ? null : snapshots.parse(published.contentSnapshot());
        Map<Long, JsonNode> draftStyles = snapshots.stylesById(draftContent);
        Map<Long, JsonNode> publishedStyles = publishedContent == null ? Map.of() : snapshots.stylesById(publishedContent);
        long filmId = filmId(draftContent);
        Set<Long> linkedStyles = filmId > 0
                ? new LinkedHashSet<>(versionQuery.linkedStyles(filmId)) : Set.of();
        for (Map.Entry<Long, JsonNode> entry : draftStyles.entrySet()) {
            long styleId = entry.getKey();
            long imageFileId = entry.getValue().path("imageFileId").asLong(0);
            if (!publishedStyles.containsKey(styleId)) {
                if (linkedStyles.contains(styleId)) {
                    if (imageFileId > 0) attachments.deleteAttachment(imageFileId);
                    if (filmId > 0) archiveRepository.unlink(filmId, styleId);
                    archiveRepository.deleteDraftStyle(styleId);
                } else {
                    // 游离草稿行：放弃草稿不删除 style 行，路线绑定保持有效；只清理草稿期间上传的替换图。
                    Map<String, Object> existing = archiveRepository.style(styleId);
                    long styleImage = existing != null && existing.get("imageFileId") instanceof Number n
                            ? n.longValue() : 0;
                    if (imageFileId > 0 && imageFileId != styleImage) attachments.deleteAttachment(imageFileId);
                }
            } else {
                long publishedImage = publishedStyles.get(styleId).path("imageFileId").asLong(0);
                if (imageFileId > 0 && imageFileId != publishedImage) attachments.deleteAttachment(imageFileId);
            }
        }
        long designFileId = draftContent.path("sourceFilm").path("designFileId").asLong(0);
        long publishedDesign = publishedContent == null ? 0 : publishedContent.path("sourceFilm").path("designFileId").asLong(0);
        if (designFileId > 0 && designFileId != publishedDesign) attachments.deleteAttachment(designFileId);
        check(versionRepository.deleteDraft(draft.versionId()) == 1, "草稿已变化，请刷新后重试");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productId", productId);
        data.put("discardedVersionId", draft.versionId());
        data.put("versionNo", published == null ? null : published.versionNo());
        return data;
    }

    /** 135 的“加一行”改为只进草稿：保留原接口，但不再发布新版本。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> appendDraftRow(FilmCommands.AppendStyle command, MultipartFile image) {
        String user = requireUser();
        check(command != null, "缺少色版行信息");
        long productId = command.productId() == null ? 0 : command.productId();
        check(productId > 0, "请选择产品");
        check(image != null && !image.isEmpty(), "请上传色版图案");
        String name = required(command.name(), 200, "色版名称");
        String colorNo = required(command.colorNo(), 100, "色号");
        String inkNo = optional(command.inkNo(), 200, "油墨");
        String printSide = optional(command.printSide(), 10, "印刷方式");
        String printOptions = FilmPrintOptions.normalize(command.printOptions());
        String finish = optional(command.finish(), 100, "色版备注");
        check(command.mesh() == null || command.mesh() > 0, "目数必须大于 0");
        FilmVersionModels.Master master = lockMaster(productId);
        FilmVersionModels.Version current = versionRepository.current(master.masterId());
        check(current != null, "该产品还没有已发布菲林版本");
        if (command.expectedVersionId() != null && command.expectedVersionId() != current.versionId())
            throw new BusinessException(409, "当前已发布版本已变化，请刷新后重试");
        FilmVersionModels.Version draft = ensureLocked(master, user);
        ObjectNode content = snapshots.parse(draft.contentSnapshot());
        refreshStyleNos(content);
        check(snapshots.stylesById(content).size() < 100, "色版行最多 100 行");
        long filmId = filmId(content);
        String styleNo = styleNumbers == null
                ? numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4)
                : styleNumbers.next(productId);
        long styleId = archiveRepository.createStyle(productId, styleNo, name, colorNo, inkNo,
                printSide, finish, command.mesh(), user);
        long imageFileId = attachments.uploadAttachment(image, BIZ_STYLE_IMAGE, styleId, null);
        archiveRepository.link(filmId, styleId, user);
        snapshots.appendStyleRow(content, styleRow(styleId, styleNo, productId, name, colorNo, inkNo,
                printSide, finish, command.mesh(), imageFileId, 0, printOptions));
        check(versionRepository.updateDraft(draft, content.toString(), user) == 1, "草稿已变化，请刷新后重试");
        FilmVersionModels.Version saved = versionRepository.version(draft.versionId());
        Map<String, Object> data = draftInfo(saved);
        data.put("styleId", styleId);
        data.put("styleNo", styleNo);
        data.put("imageFileId", imageFileId);
        return data;
    }

    private FilmVersionModels.Version ensureLocked(FilmVersionModels.Master master, String user) {
        FilmVersionModels.Version existing = versionRepository.draft(master.masterId());
        if (existing != null) return existing;
        FilmVersionModels.Version published = versionRepository.current(master.masterId());
        if (published == null) throw new BusinessException(409, "该产品还没有已发布菲林版本，请先发布首版");
        ObjectNode content = snapshots.parse(published.contentSnapshot()).deepCopy();
        // 历史发布快照可能包含之后才作废的行；新草稿只从当前非作废行开始，历史版本快照不动。
        dropVoidRows(content);
        // 草稿是未来版本工作副本：色版号取当前主数据；已发布快照不改。
        refreshStyleNos(content);
        int versionNo = versionRepository.nextNumber(master.masterId());
        long id = versionRepository.insert(master.masterId(), versionNo, content.toString(), user);
        FilmVersionModels.Version created = versionRepository.version(id);
        check(created != null, "草稿创建失败");
        return created;
    }

    private Map<String, Object> draftInfo(FilmVersionModels.Version draft) {
        ObjectNode content = snapshots.parse(draft.contentSnapshot());
        refreshStyleNos(content);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("versionId", draft.versionId());
        data.put("versionNo", draft.versionNo());
        data.put("revision", draft.revision());
        data.put("status", draft.status().name());
        data.put("filmName", content.path("sourceFilm").path("filmName").asText(null));
        data.put("designFileId", content.path("sourceFilm").path("designFileId").isNumber()
                ? content.path("sourceFilm").path("designFileId").asLong() : null);
        data.put("styles", stylesWithCoPlate(content.path("styles")));
        data.put("styleCount", content.path("styles").size());
        return data;
    }

    /** 草稿样式来自版本快照；共版是独立维护的手动关系，读取时按当前 style 表补上，不改历史快照。 */
    private JsonNode stylesWithCoPlate(JsonNode styles) {
        if (coPlateQuery == null || !styles.isArray()) return styles;
        List<Long> ids = new ArrayList<>();
        for (JsonNode style : styles) {
            long styleId = style.path("styleId").asLong(0);
            if (styleId > 0) ids.add(styleId);
        }
        if (ids.isEmpty()) return styles;
        Map<Long, FilmStyleCoPlateQuery.Group> groups = coPlateQuery.groups(ids);
        for (JsonNode style : styles) {
            if (!style.isObject()) continue;
            ObjectNode row = (ObjectNode) style;
            long styleId = row.path("styleId").asLong(0);
            FilmStyleCoPlateQuery.Group group = groups.get(styleId);
            if (group != null && group.groupId() != null) {
                row.put("coPlateGroupId", group.groupId());
                row.put("coPlateLabel", group.label());
            }
        }
        return styles;
    }

    private FilmVersionModels.Master lockMaster(long productId) {
        FilmVersionModels.Master master = versionRepository.master(productId, true);
        if (master == null) throw new BusinessException(409, "该产品还没有菲林规范，请先新建菲林");
        return master;
    }

    private static long filmId(ObjectNode content) {
        return content.path("sourceFilm").path("filmId").asLong(0);
    }

    /** 草稿/新版本按当前主数据刷新色版号；历史发布快照不改。 */
    private boolean refreshStyleNos(ObjectNode content) {
        Map<Long, JsonNode> rows = snapshots.stylesById(content);
        if (rows.isEmpty()) return false;
        return snapshots.refreshStyleNos(content, versionQuery.styleNos(rows.keySet()));
    }

    /** 当前色版行状态；一次批量 IN 查询，供草稿生成与发布复用。 */
    private Map<Long, String> styleStatuses(Collection<Long> ids) {
        Map<Long, String> result = new LinkedHashMap<>();
        if (ids.isEmpty()) return result;
        for (Map<String, Object> style : versionQuery.styles(new ArrayList<>(ids)))
            result.put(((Number) style.get("styleId")).longValue(), Objects.toString(style.get("status"), null));
        return result;
    }

    /** 从快照剔除当前已作废的色版行；只改草稿/新版本内容，历史版本快照不动。 */
    private void dropVoidRows(ObjectNode content) {
        Map<Long, JsonNode> rows = snapshots.stylesById(content);
        if (rows.isEmpty()) return;
        Map<Long, String> statuses = styleStatuses(rows.keySet());
        for (Long styleId : new ArrayList<>(rows.keySet())) {
            if (!FilmEngineeringQuery.STYLE_VOID.equals(statuses.get(styleId))) continue;
            snapshots.removeStyle(content, styleId);
        }
    }

    private static Map<String, Object> styleRow(long styleId, String styleNo, long productId, String name,
                                                 String colorNo, String inkNo, String printSide, String finish,
                                                 Integer mesh, long imageFileId, int revision, String printOptions) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("styleId", styleId);
        row.put("styleNo", styleNo);
        row.put("name", name);
        row.put("productId", productId);
        row.put("colorNo", colorNo);
        row.put("printSide", printSide);
        row.put("printOptions", printOptions);
        row.put("finish", finish);
        row.put("mesh", mesh);
        row.put("imageFileId", imageFileId);
        row.put("revision", revision);
        return row;
    }

    private static Map<Integer, MultipartFile> slotMap(int rowCount, List<MultipartFile> images, List<Integer> slots) {
        List<MultipartFile> files = images == null ? List.of() : images;
        List<Integer> positions = slots == null ? List.of() : slots;
        check(files.size() == positions.size(), "色版图片与行号不匹配，请刷新后重试");
        Map<Integer, MultipartFile> result = new LinkedHashMap<>();
        for (int index = 0; index < files.size(); index += 1) {
            MultipartFile file = files.get(index);
            Integer slot = positions.get(index);
            check(file != null && !file.isEmpty(), "色版图片不能为空");
            check(slot != null && slot >= 0 && slot < rowCount, "色版图片与行号不匹配，请刷新后重试");
            check(result.put(slot, file) == null, "一个色版行只能上传一张图案");
        }
        return result;
    }

    private static String text(JsonNode node, String key) {
        return node.path(key).isTextual() ? node.path(key).asText() : null;
    }

    private static Integer number(JsonNode node, String key) {
        return node.path(key).isNumber() ? node.path(key).asInt() : null;
    }

    /** 保存草稿时应用待定共版：同次提交的新行与已有行都按行下标/色版ID解析目标。 */
    private void applyPendingCoPlate(List<FilmCommands.DraftStyle> rows, List<Long> styleIds) {
        List<Long> targets = new ArrayList<>();
        boolean any = false;
        for (int index = 0; index < rows.size(); index += 1) {
            FilmCommands.DraftStyle row = rows.get(index);
            Long target = FilmStyleCoPlateService.resolvePendingTarget(index, row.coPlateStyleId(),
                    row.coPlateRowIndex(), styleIds);
            if (target != null) any = true;
            targets.add(target);
        }
        if (!any) return;
        if (coPlateService == null) throw new BusinessException(500, "共版服务未就绪，请稍后重试");
        coPlateService.applyPending(styleIds, targets);
    }

    private static String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private static String required(String value, int max, String label) {
        String text = optionalText(value, max, label);
        check(text != null, "请填写" + label);
        return text;
    }

    private static String optional(String value, int max, String label) {
        return optionalText(value, max, label);
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }
}
