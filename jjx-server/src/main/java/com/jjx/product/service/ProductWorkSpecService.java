package com.jjx.product.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.dto.ProductWorkSpecDTO;
import com.jjx.product.domain.dto.ProductWorkSpecDraftDTO;
import com.jjx.system.service.AttachmentRefService;
import com.jjx.system.service.AttachmentAccessService;
import com.jjx.system.service.AttachmentRefOperationLogRecorder;
import com.jjx.system.domain.dto.AttachmentRefDTO;
import com.jjx.system.domain.dto.AttachmentRefMetadataDTO;
import com.jjx.common.constant.UserConstants;
import com.jjx.product.domain.dto.PrintSpecRemarksDTO;
import com.jjx.product.domain.dto.ColorCheckDTO;
import com.jjx.product.enums.ProcessCategoryEnum;
import com.jjx.product.enums.ColorCheckItemEnum;
import com.jjx.product.enums.ColorCheckResultEnum;
import com.jjx.common.constant.LogActions;
import com.jjx.common.enums.YesNoEnum;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.mapper.SysOperLogMapper;
import com.jjx.system.utils.OperLogDetailBuilder;
import com.jjx.product.domain.vo.ProductFullVO;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.domain.entity.SysAttachmentRef;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;

@Service
@RequiredArgsConstructor
public class ProductWorkSpecService {
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkBatchService inkBatches;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkKitService inkKit;
    @org.springframework.beans.factory.annotation.Autowired private WorkSpecMaterialSchemeService materialSchemes;
    @org.springframework.beans.factory.annotation.Autowired private AttachmentRefService draftRefs;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private com.jjx.system.service.AttachmentDisplayNameService displayNames;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private WorkSpecDraftRowService draftRows;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.system.service.AttachmentDocumentTypeService docTypes;
    @org.springframework.beans.factory.annotation.Autowired private AttachmentAccessService draftAccess;
    private static final Set<String> EMBOSS_KEYS = Set.of("setupHeight", "requiredHeight", "upperTemperature", "lowerTemperature", "pressTime", "holdTime");
    private static final List<String> EMBOSS_ORDER = List.of("setupHeight", "requiredHeight", "upperTemperature", "lowerTemperature", "pressTime", "holdTime");
    private static final Map<String, String> EMBOSS_LABELS = Map.of(
        "setupHeight", "凹凸调机高度", "requiredHeight", "凹凸要求高度",
        "upperTemperature", "凹凸上模温度", "lowerTemperature", "凹凸下模温度",
        "pressTime", "凹凸下压时间", "holdTime", "凹凸保持时间");
    private static final Map<String, String> COLOR_LABELS = Map.of(
        "#252525", "黑色", "#ed00df", "品红", "#e53935", "红色", "#1565c0", "蓝色");
    private static final Set<String> COLORS = Set.of("#252525", "#ed00df", "#e53935", "#1565c0");
    /** 统一业务模块名：作业规范的保存/负责人变更/升级/定版等流水都归到这里（dev-20261020-015）。 */
    private static final String WORK_SPEC_MODULE = "产品作业规范";
    private final ProductWorkSpecMapper mapper;
    private final SysAttachmentMapper attachments;
    private final SysAttachmentRefMapper attachmentRefs;
    private final IProductService products;
    private final ObjectMapper json;
    private final ProductWorkSpecChangeService changeService;
    private final SysOperLogMapper operLogs;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.system.service.ProductCustomerDocumentService customerDocuments;
    private static final List<ProcessCategoryEnum> PRINT_GROUPS = List.of(
            ProcessCategoryEnum.PANEL, ProcessCategoryEnum.UP_LINE, ProcessCategoryEnum.DOWN_LINE);
    /** 同一事务内复用产品聚合（任务码 dev-20261211-026）；入口显式开启并关闭，避免跨请求返回陈旧数据。 */
    private static final ThreadLocal<Map<Long, ProductFullVO>> PRODUCT_CACHE = new ThreadLocal<>();

    public ProductCacheScope beginProductCache() {
        if (PRODUCT_CACHE.get() != null) return new ProductCacheScope(null);
        PRODUCT_CACHE.set(new HashMap<>());
        return new ProductCacheScope(PRODUCT_CACHE::remove);
    }

    public static final class ProductCacheScope implements AutoCloseable {
        private Runnable cleanup;
        private ProductCacheScope(Runnable cleanup) { this.cleanup = cleanup; }
        @Override public void close() {
            if (cleanup == null) return;
            Runnable action = cleanup;
            cleanup = null;
            action.run();
        }
    }

    public ObjectNode get(Long id) {
        String raw = mapper.read(id);
        if (draftRows != null && (raw == null || raw.isBlank())) {
            // 无草稿/待审核：按最新已发布版本只读展示（任务 dev-20261210-003）。
            var published = draftRows.latestPublished(id);
            if (published != null) {
                ObjectNode snapshot = parse(String.valueOf(published.get("specJson")));
                snapshot.put("finalizedVersionId", ((Number) published.get("versionId")).longValue());
                snapshot.put("finalizedVersionNo", String.valueOf(published.get("versionNo")));
                return response(id, snapshot.toString());
            }
        }
        if (raw == null || raw.isBlank()) return response(id, raw);
        // 草稿返回时按 dieRowRefs.dieId 回填刀模台账当前库位；发布版本走上面的冻结快照，不经过这里。
        ObjectNode spec = parse(raw);
        if (enrichDieLocations(spec)) raw = spec.toString();
        return response(id, raw);
    }

    /** 按行级刀模关联补当前库位，只改返回体、不落库；查询失败保持原样。 */
    private boolean enrichDieLocations(ObjectNode spec) {
        if (jdbc == null) return false;
        JsonNode refs = spec.path("dieRowRefs");
        if (!refs.isObject() || refs.isEmpty()) return false;
        Set<Long> dieIds = new java.util.LinkedHashSet<>();
        refs.fields().forEachRemaining(entry -> {
            long dieId = entry.getValue().path("dieId").asLong(0);
            if (dieId > 0) dieIds.add(dieId);
        });
        if (dieIds.isEmpty()) return false;
        String placeholders = String.join(",", java.util.Collections.nCopies(dieIds.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT die_id,location,location_id,slot_no FROM engineering_die WHERE del_flag='0' AND die_id IN (" + placeholders + ")",
                dieIds.toArray());
        // 新位置字段（dev-20261215-022）：按 location_id 单表批量取标准名称，展示标准名+格内序号；旧文本仅作历史回退。
        java.util.Set<Long> locationIds = new java.util.LinkedHashSet<>();
        for (var row : rows) {
            Object locationId = row.get("location_id");
            if (locationId instanceof Number number) locationIds.add(number.longValue());
        }
        Map<Long, String> locationNames = new java.util.HashMap<>();
        if (!locationIds.isEmpty()) {
            String locPlaceholders = String.join(",", java.util.Collections.nCopies(locationIds.size(), "?"));
            for (var row : jdbc.queryForList(
                    "SELECT location_id,location_name FROM inventory_storage_location WHERE location_id IN (" + locPlaceholders + ")",
                    locationIds.toArray())) {
                Object locationId = row.get("location_id");
                if (locationId instanceof Number number)
                    locationNames.put(number.longValue(), Objects.toString(row.get("location_name"), ""));
            }
        }
        Map<Long, String> locations = new java.util.HashMap<>();
        for (var row : rows) {
            Object dieId = row.get("die_id");
            if (!(dieId instanceof Number dieNumber)) continue;
            String label = null;
            Object locationId = row.get("location_id");
            if (locationId instanceof Number locationNumber) {
                String name = locationNames.get(locationNumber.longValue());
                if (name != null && !name.isBlank()) {
                    Object slot = row.get("slot_no");
                    label = slot instanceof Number slotNumber && slotNumber.intValue() >= 1 && slotNumber.intValue() <= 99
                            ? name + "-" + slotNumber.intValue()
                            : name;
                }
            }
            if (label == null) label = Objects.toString(row.get("location"), "");
            locations.put(dieNumber.longValue(), label);
        }
        if (locations.isEmpty()) return false;
        ObjectNode dieLocation = spec.get("dieLocation") instanceof ObjectNode existing
                ? existing
                : spec.putObject("dieLocation");
        boolean changed = false;
        var entries = refs.fields();
        while (entries.hasNext()) {
            var entry = entries.next();
            if (!(entry.getValue() instanceof ObjectNode ref)) continue;
            String location = locations.get(ref.path("dieId").asLong(0));
            if (location == null) continue;
            dieLocation.put(entry.getKey(), location);
            ref.put("location", location);
            changed = true;
        }
        return changed;
    }

    /** 只有草稿（DRAFT 版本行）可编辑（dev-20261210-003）；旧模型（无草稿行服务）不拦。 */
    private void requireDraftRow(Long id) {
        if (draftRows != null && draftRows.draftRowId(id) == null)
            throw new BusinessException("当前没有未定版草稿，请先从已定版版本升级");
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode save(Long id, ProductWorkSpecDTO dto) {
        requireDraftRow(id);
        RequestData request = new RequestData(id);
        Map<String, Object> row = lock(id);
        String oldRaw = raw(row);
        checkRevision(dto.getRevision(), oldRaw);
        validate(id, dto);
        ObjectNode next = parse(json.valueToTree(dto).toString());
        next.remove(List.of("revision", "projectMaterialsAcknowledgement"));
        preserveProjectMaterials(oldRaw, next);
        ObjectNode oldContent = parse(oldRaw).deepCopy();
        preserveJsonObjects(oldContent, next);
        requireOwner(oldContent);
        if (inkBatches != null) inkBatches.reconcileSpec(oldContent, next);
        checkProjectMaterials(id, next, dto.getProjectMaterialsAcknowledgement(), "保存",
                next.hasNonNull("projectMaterials") ? request.full() : null);
        oldContent.remove(java.util.List.of("confirmedBy", "confirmedAt", "confirmedSource"));
        // 整组备注由专用入口维护；旧客户端保存其他规范内容也不能覆盖它。
        if (oldContent.has("printRemarks")) next.set("printRemarks", oldContent.get("printRemarks").deepCopy());
        // 分色检查表同样由专用入口维护；通用保存不得覆盖或清空。
        if (oldContent.has("colorCheck")) next.set("colorCheck", oldContent.get("colorCheck").deepCopy());
        // 客供定版打印由专用入口维护；通用保存未显式提交时不得清空。
        if (!next.hasNonNull("customerPrintAttachmentIds") && oldContent.hasNonNull("customerPrintAttachmentIds"))
            next.set("customerPrintAttachmentIds", oldContent.get("customerPrintAttachmentIds").deepCopy());
        for (String key : List.of("draftManaged", "draftAttachments", "preparedById", "preparedByName", "basedOnVersionId", "finalizedVersionId", "finalizedFromRevision"))
            if (oldContent.has(key)) next.set(key, oldContent.get(key).deepCopy());
        changeService.attachSources(id, oldContent, next);
        if (sameContent(oldContent, next)) return response(id, oldRaw, request);
        beginEdit(oldContent, next);
        mapper.write(id, next.toString());
        recordOperation(id, "保存草稿", oldContent, next, request);
        return response(id, afterWrite(id, next.toString()), request);
    }

    public List<Map<String, Object>> responsibleUsers() {
        var users = mapper.responsibleUsers(UserConstants.USER_STATUS_NORMAL);
        if (users.isEmpty()) throw new BusinessException("暂无可选择的工程人员");
        return users;
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode claim(Long id) {
        RequestData request = new RequestData(id);
        ObjectNode before = parse(raw(lock(id)));
        Long actor = SecurityUtils.getUserId();
        String name = responsibleName(actor);
        if (draftRows == null) {
            if (mapper.claim(id, actor, name) != 1)
                throw new BusinessException("已被他人制定或已定版，请重新加载作业规范");
            ObjectNode afterLegacy = parse(mapper.read(id));
            recordOperation(id, "制定规范", before, afterLegacy, request);
            return response(id, mapper.read(id), request);
        }
        if (before.hasNonNull("preparedById") || draftRows.activeRowId(id) != null || draftRows.hasPublished(id))
            throw new BusinessException("已被他人制定或已定版，请重新加载作业规范");
        // 草稿改为版本行（dev-20261210-003）：认领时建 DRAFT 行，后续保存直接写该行。
        draftRows.ensureDraft(id, null, SecurityUtils.getUsername());
        ObjectNode after = before.deepCopy();
        after.put("preparedById", actor);
        after.put("preparedByName", name);
        after.put("draftManaged", true);
        mapper.write(id, after.toString());
        recordOperation(id, "制定规范", before, after, request);
        return response(id, afterWrite(id, after.toString()), request);
    }

    @Transactional(rollbackFor = Exception.class)
    public void discardDraft(Long id) {
        if (draftRows == null) throw new BusinessException("当前版本不支持放弃草稿");
        ObjectNode before = parse(raw(lock(id)));
        if (draftRows.draftRowId(id) == null) throw new BusinessException("当前没有未定版草稿");
        if (!Objects.equals(before.path("preparedById").asLong(), SecurityUtils.getUserId()) && !canAssignOwner())
            throw new BusinessException("只有当前制定负责人或工程主管可以放弃草稿");
        draftRows.discardDraft(id);
        ObjectNode after = json.createObjectNode();
        after.put("draftManaged", false);
        recordOperation(id, "放弃草稿", before, after);
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode transfer(Long id, ProductWorkSpecDraftDTO input) {
        RequestData request = new RequestData(id);
        String previous = raw(lock(id));
        checkRevision(input.getRevision(), previous);
        ObjectNode before = parse(previous);
        if (!before.hasNonNull("preparedById") || before.hasNonNull("finalizedVersionId"))
            throw new BusinessException("只有制定中的作业规范可以转交/改派");
        boolean owner = Objects.equals(before.path("preparedById").asLong(), SecurityUtils.getUserId());
        if (!owner && !canAssignOwner()) throw new BusinessException("只有当前制定负责人或工程主管可以转交/改派");
        if (!Boolean.TRUE.equals(input.getOwnerTransferConfirmed())) throw new BusinessException("转交/改派负责人需要确认");
        Long target = input.getPreparedById();
        String name = responsibleName(target);
        if (Objects.equals(target, before.path("preparedById").asLong())) throw new BusinessException("请选择其他负责人");
        ObjectNode after = before.deepCopy();
        after.put("preparedById", target); after.put("preparedByName", name); after.put("draftManaged", true);
        mapper.write(id, after.toString());
        recordOperation(id, (owner ? "转交：" : "改派：") + ownerLabel(before) + "→" + name, before, after, request);
        return response(id, mapper.read(id), request);
    }

    private String responsibleName(Long id) {
        return mapper.responsibleUsers(UserConstants.USER_STATUS_NORMAL).stream()
            .filter(row -> Objects.equals(((Number) row.get("id")).longValue(), id))
            .map(row -> Objects.toString(row.get("name"), "")).findFirst()
            .orElseThrow(() -> new BusinessException("制定负责人必须是工程人员"));
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode saveDraft(Long id, ProductWorkSpecDraftDTO input) {
        // 本次保存创建的附件引用日志跟随作业规范模块，不改产品模块其它附件日志。
        return AttachmentRefOperationLogRecorder.withModule(WORK_SPEC_MODULE, () -> {
            // 图片库维护（engineering:drawing:edit）只放宽本次保存内 work_spec 来源的附件权限，不改变其它入口。
            if (!Boolean.TRUE.equals(input.getImageMaintenance())) return doSaveDraft(id, input);
            com.jjx.common.context.ImageMaintenanceContext.begin();
            try {
                return doSaveDraft(id, input);
            } finally {
                com.jjx.common.context.ImageMaintenanceContext.end();
            }
        });
    }

    private ObjectNode doSaveDraft(Long id, ProductWorkSpecDraftDTO input) {
        requireDraftRow(id);
        RequestData request = new RequestData(id);
        String previous = raw(lock(id));
        checkRevision(input.getRevision(), previous);
        ObjectNode old = parse(previous);
        // 待审核期间草稿只读：作业规范保存与图片库维护两个入口都在这里拦（dev-20261205-020）。
        if (old.hasNonNull("pendingVersionId"))
            throw new BusinessException("作业规范已提交审核，审核通过前不能修改草稿附件");
        // 图片库维护只提交附件清单，不接受正文，避免借用该入口改作业规范正文。
        boolean imageMaintenance = Boolean.TRUE.equals(input.getImageMaintenance());
        if (imageMaintenance) input.setSpec(null);
        ObjectNode next = input.getSpec() == null ? old.deepCopy() : json.valueToTree(input.getSpec());
        next.remove(List.of("revision", "confirmedBy", "confirmedAt", "confirmedSource"));
        for (String key : List.of("printRemarks", "colorCheck", "basedOnVersionId", "finalizedVersionId", "finalizedFromRevision"))
            if (old.has(key)) next.set(key, old.get(key).deepCopy());
        if (!next.hasNonNull("customerPrintAttachmentIds") && old.hasNonNull("customerPrintAttachmentIds"))
            next.set("customerPrintAttachmentIds", old.get("customerPrintAttachmentIds").deepCopy());
        next.remove("projectMaterialsAcknowledgement");
        preserveProjectMaterials(previous, next);
        preserveJsonObjects(old, next);

        next.put("draftManaged", true);
        requireImageWrite(old, input);
        // 图片库维护只动附件，不触发正文侧的墨水批次重算与项目材料确认门槛。
        if (!imageMaintenance) {
            if (inkBatches != null) inkBatches.reconcileSpec(old, next);
            checkProjectMaterials(id, next, input.getSpec() == null ? null : input.getSpec().getProjectMaterialsAcknowledgement(), "保存",
                    next.hasNonNull("projectMaterials") ? request.full() : null);
        }
        if (input.getPreparedById() != null && !Objects.equals(input.getPreparedById(), old.path("preparedById").asLong()))
            throw new BusinessException("请使用转交/改派操作变更负责人");
        next.set("preparedById", old.get("preparedById"));
        next.set("preparedByName", old.get("preparedByName"));
        if (input.getAttachments() == null) {
            if (!old.path("draftManaged").asBoolean()) throw new BusinessException("首次保存请提交完整附件清单");
            if (old.has("draftAttachments")) next.set("draftAttachments", old.get("draftAttachments").deepCopy());
        } else {
            var manifest = next.putArray("draftAttachments");
            Set<Long> ids = new java.util.HashSet<>();
            Map<String, Integer> nameSeq = new java.util.LinkedHashMap<>();
            // 一次取出本产品已有引用，替代逐附件 select；资料类型/默认打印/命名基名按类型复用。
            Map<Long, Long> existingRefs = workSpecRefsByAttachment(id);
            Map<String, Boolean> engineeringTypes = new HashMap<>();
            Map<String, java.util.Optional<Integer>> typeDefaultPrints = new HashMap<>();
            Map<String, java.util.Optional<String>> displayBases = new HashMap<>();
            for (var item : input.getAttachments()) {
                if (item == null || item.getAttachmentId() == null || !ids.add(item.getAttachmentId())) throw new BusinessException("附件清单存在空项或重复文件");
                String docType = Objects.toString(item.getDocumentType(), "").trim();
                // 允许空类型暂存（待归类），定版前由 WorkSpecDocsetSnapshotService 统一拦截。
                if (!docType.isBlank() && !engineeringTypes.computeIfAbsent(docType, type -> mapper.engineeringType(type) > 0))
                    throw new BusinessException("工程图集只能使用工程技术资料类型");
                SysAttachment file = attachments.selectActiveForUpdate(item.getAttachmentId());
                if (file == null) throw new BusinessException("附件不存在或已删除");
                boolean alreadyInDraft = false;
                for (JsonNode oldEntry : old.path("draftAttachments"))
                    if (oldEntry.path("attachmentId").asLong() == file.getId()) { alreadyInDraft = true; break; }
                if (!(Boolean.TRUE.equals(input.getImageMaintenance()) && alreadyInDraft)) draftAccess.checkRead(file);
                if (Boolean.TRUE.equals(item.getPrint()) && !previewable(file)) throw new BusinessException("打印清单只能选择图片或PDF");
                AttachmentRefDTO ref = new AttachmentRefDTO();
                ref.setAttachmentId(file.getId()); ref.setSourceType("work_spec"); ref.setSourceId(id); ref.setProductId(id); ref.setDocumentType(item.getDocumentType());
                WorkSpecRef resolved = workSpecRef(id, ref, existingRefs);
                Long refId = resolved.id();
                AttachmentRefMetadataDTO meta = new AttachmentRefMetadataDTO();
                meta.setDocumentType(item.getDocumentType()); meta.setRemark(item.getRemark()); meta.setSortOrder(manifest.size());
                // 新建引用只由 create() 写「附件新增」；自动生成的展示名/排序不另记附件资料修改。
                if (resolved.created()) draftRefs.initAutoNamed(refId, meta);
                else draftRefs.updateAutoNamed(refId, meta);
                ObjectNode entry = manifest.addObject();
                entry.put("attachmentId", file.getId()); entry.put("documentType", item.getDocumentType());
                entry.put("remark", Objects.toString(item.getRemark(), "")); entry.put("sortOrder", manifest.size() - 1);
                // 默认打印读类型规则（产品彩图/确认图为 false），无规则或非图片/PDF 时回退原有判断。
                Integer typeDefaultPrint = docType.isBlank() ? null
                        : typeDefaultPrints.computeIfAbsent(docType, type -> java.util.Optional.ofNullable(mapper.typeDefaultPrint(type))).orElse(null);
                entry.put("print", item.getPrint() != null
                        ? item.getPrint()
                        : previewable(file) && (typeDefaultPrint == null || typeDefaultPrint == 1));
                // 作业规范图片展示名：机种号-类型[-子类型]-序号；只填空名，不覆盖人工命名。
                if (!docType.isBlank() && displayNames != null) {
                    String base = displayBases.computeIfAbsent(docType, type -> java.util.Optional.ofNullable(displayNames.workSpecImageBase(id, type))).orElse(null);
                    if (base != null) {
                        String name = displayNames.numbered(base, nameSeq.merge(docType, 1, Integer::sum));
                        if (name != null) mapper.fillWorkSpecDisplayName(id, file.getId(), name, "work_spec");
                    }
                }
                entry.put("sha256", Objects.toString(file.getSha256(), ""));
            }
            for (JsonNode item : old.path("draftAttachments")) {
                long fileId = item.path("attachmentId").asLong();
                if (!ids.contains(fileId)) draftRefs.detachWorkSpecFile(id, fileId);
            }
            if (next.hasNonNull("structureFileId") && !ids.contains(next.path("structureFileId").asLong())) next.putNull("structureFileId");
        }
        // 类型变更会重排同组名称，待本次引用操作全部完成后再固化最终展示名；结果同时供响应复用。
        Map<Long, Map<String, Object>> files = draftFilesById(id);
        request.draftFiles(files);
        syncDraftAttachmentNames(next, files);
        if (input.getSpec() != null) {
            input.getSpec().setStructureFileId(next.hasNonNull("structureFileId") ? next.path("structureFileId").asLong() : null);
            validate(id, input.getSpec());
            changeService.attachSources(id, old, next);
        }
        String responseRaw = previous;
        if (!sameContent(old, next)) {
            beginEdit(old, next);
            mapper.write(id, next.toString());
            recordOperation(id, "保存草稿", old, next, request);
            responseRaw = afterWrite(id, next.toString());
        }
        return response(id, responseRaw, request);
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode upgradeDraft(Long id, ProductWorkSpecDraftDTO input) {
        return AttachmentRefOperationLogRecorder.withModule(WORK_SPEC_MODULE, () -> doUpgradeDraft(id, input));
    }

    private ObjectNode doUpgradeDraft(Long id, ProductWorkSpecDraftDTO input) {
        RequestData request = new RequestData(id);
        String previous = raw(lock(id));
        // 无草稿正文（已发布版本直接升级）没有可保护的编辑内容；revision 来自 get 合成快照，不能拿空串比对。
        if (previous != null && !previous.isBlank()) checkRevision(input.getRevision(), previous);
        if (input.getBaseVersionId() == null || !Objects.equals(id, mapper.versionProduct(input.getBaseVersionId()))) throw new BusinessException("请选择本产品的定版版本");
        ObjectNode snapshot = parse(mapper.versionSnapshot(input.getBaseVersionId()));
        if (!snapshot.path("spec").isObject() || !snapshot.path("files").isArray()) throw new BusinessException("该版本缺少完整快照，不能复制为草稿");
        ObjectNode source = ((ObjectNode) snapshot.path("spec")).deepCopy();
        source.remove(List.of("revision", "sourceRevision", "sourceData", "draftFiles", "approved", "confirmedAt", "confirmedBy", "confirmedSource", "finalizedVersionId", "finalizedFromRevision"));
        // 已保存草稿包含修订内容时不覆盖；调用方需先处理现有草稿。
        ObjectNode old = parse(previous);
        if (draftRows != null && draftRows.activeRowId(id) != null)
            throw new BusinessException("当前已有未定版草稿，请先处理当前草稿");
        if (old.path("draftManaged").asBoolean() && !old.hasNonNull("finalizedVersionId")) throw new BusinessException("当前已有未定版草稿，请先处理当前草稿");
        if (old.path("draftManaged").asBoolean() && old.hasNonNull("preparedById")
                && !Objects.equals(old.path("preparedById").asLong(), SecurityUtils.getUserId()) && !canAssignOwner())
            throw new BusinessException("当前作业规范由 " + ownerLabel(old) + " 制定，只有负责人或工程主管可以升级");
        source.put("draftManaged", true); source.put("basedOnVersionId", input.getBaseVersionId());
        if (!source.path("draftAttachments").isArray()) throw new BusinessException("该版本缺少统一附件清单，不能复制为草稿");
        Set<Long> selected = new java.util.HashSet<>();
        Map<Long, Long> existingRefs = workSpecRefsByAttachment(id);
        for (JsonNode entry : source.path("draftAttachments")) {
            long attachmentId = entry.path("attachmentId").asLong();
            SysAttachment file = attachments.selectActiveForUpdate(attachmentId);
            if (file == null || !selected.add(attachmentId)) throw new BusinessException("原定版文件缺失或清单重复");
            draftAccess.checkRead(file);
            AttachmentRefDTO ref = new AttachmentRefDTO(); ref.setAttachmentId(attachmentId);
            ref.setSourceType("work_spec"); ref.setSourceId(id); ref.setProductId(id); ref.setDocumentType(entry.path("documentType").asText());
            WorkSpecRef resolved = workSpecRef(id, ref, existingRefs);
            AttachmentRefMetadataDTO meta = new AttachmentRefMetadataDTO();
            meta.setDocumentType(entry.path("documentType").asText());
            meta.setRemark(entry.path("remark").asText("")); meta.setSortOrder(entry.path("sortOrder").asInt());
            if (resolved.created()) draftRefs.initAutoNamed(resolved.id(), meta);
            else draftRefs.updateAutoNamed(resolved.id(), meta);
        }
        for (JsonNode entry : old.path("draftAttachments"))
            if (!selected.contains(entry.path("attachmentId").asLong())) draftRefs.detachWorkSpecFile(id, entry.path("attachmentId").asLong());
        Map<Long, Map<String, Object>> files = draftFilesById(id);
        request.draftFiles(files);
        syncDraftAttachmentNames(source, files);
        // 升级=复制源版本条目生成 DRAFT 行（dev-20261210-003），正文随后写入该行。
        if (draftRows != null) draftRows.ensureDraft(id, input.getBaseVersionId(), SecurityUtils.getUsername());
        mapper.write(id, source.toString());
        recordOperation(id, "从旧版升级", old, source, request);
        return response(id, afterWrite(id, source.toString()), request);
    }

    private record WorkSpecRef(Long id, boolean created) {}

    private Map<Long, Long> workSpecRefsByAttachment(Long productId) {
        Map<Long, Long> existing = new HashMap<>();
        List<SysAttachmentRef> refs = attachmentRefs.selectList(new QueryWrapper<SysAttachmentRef>()
                .in("source_type", "product", "work_spec").eq("source_id", productId)
                .eq("deleted", false).ne("ref_state", "draft").orderByAsc("id"));
        if (refs != null) {
            for (SysAttachmentRef ref : refs) {
                if (ref != null && ref.getAttachmentId() != null && ref.getId() != null)
                    existing.putIfAbsent(ref.getAttachmentId(), ref.getId());
            }
        }
        return existing;
    }

    private WorkSpecRef workSpecRef(Long productId, AttachmentRefDTO request, Map<Long, Long> existing) {
        Long refId = existing.get(request.getAttachmentId());
        if (refId != null) return new WorkSpecRef(refId, false);
        Long created = draftRefs.create(request);
        if (request.getAttachmentId() != null) existing.put(request.getAttachmentId(), created);
        return new WorkSpecRef(created, true);
    }

    private boolean previewable(SysAttachment file) {
        return Objects.toString(file.getFileType(), "").startsWith("image/") || Objects.toString(file.getFileName(), "").toLowerCase(java.util.Locale.ROOT).matches(".*\\.(pdf|png|jpg|jpeg|webp|gif|bmp|svg)$");
    }
    private void beginEdit(ObjectNode old, ObjectNode next) {
        if (old.hasNonNull("finalizedVersionId")) next.set("basedOnVersionId", old.get("finalizedVersionId"));
        next.remove(List.of("finalizedVersionId", "finalizedFromRevision"));
    }
    private boolean sameContent(ObjectNode before, ObjectNode after) {
        // JSON落库读取会把小范围Long还原为Int；按归一后的值比较，避免无改动生成流水。
        return parse(before.toString()).equals(parse(after.toString()));
    }
    public void recordOperation(Long id, String action, ObjectNode before, ObjectNode after) {
        recordOperation(id, action, before, after, new RequestData(id));
    }
    private void recordOperation(Long id, String action, ObjectNode before, ObjectNode after, RequestData request) {
        SysOperLog event = new SysOperLog();
        event.setModule(WORK_SPEC_MODULE); event.setBizType("product"); event.setBizId(id.toString());
        event.setBusinessType(BusinessType.UPDATE.getCode()); event.setAction(action);
        event.setUserId(SecurityUtils.getUserId()); event.setUsername(SecurityUtils.getUsername()); event.setRealName(SecurityUtils.getDisplayName());
        event.setStatus(YesNoEnum.YES.getCode()); event.setCreateTime(LocalDateTime.now());
        ObjectNode detail = json.createObjectNode();
        detail.put("beforeRevision", digest(before.toString())); detail.put("afterRevision", digest(after.toString()));
        detail.put("preparedByBefore", before.path("preparedByName").asText(""));
        detail.put("preparedByAfter", after.path("preparedByName").asText(""));
        if (after.has("finalizedVersionId")) detail.set("versionId", after.get("finalizedVersionId"));
        if (after.has("versionId")) detail.set("versionId", after.get("versionId"));
        if (after.has("versionNo")) detail.set("versionNo", after.get("versionNo"));
        if (after.has("basedOnVersionId")) detail.set("basedOnVersionId", after.get("basedOnVersionId"));
        if (after.has("status")) detail.set("status", after.get("status"));
        // 兼容：保留字段名快照供技术排查，但人话差异单独写 changes，页面与流水都不再只显示字段名/附件数量。
        java.util.Set<String> keys = new java.util.TreeSet<>(); before.fieldNames().forEachRemaining(keys::add); after.fieldNames().forEachRemaining(keys::add);
        var changed = detail.putArray("changedFields");
        keys.stream().filter(key -> !Objects.equals(before.get(key), after.get(key))).forEach(changed::add);
        Map<Long, JsonNode> oldFiles = attachmentEntries(before), newFiles = attachmentEntries(after);
        Map<Long, String> names = attachmentNames(oldFiles, newFiles);
        List<Long> oldIds = new ArrayList<>(oldFiles.keySet()), newIds = new ArrayList<>(newFiles.keySet());
        detail.set("added", json.valueToTree(newIds.stream().filter(file -> !oldIds.contains(file)).toList()));
        detail.set("removed", json.valueToTree(oldIds.stream().filter(file -> !newIds.contains(file)).toList()));
        detail.set("addedFiles", json.valueToTree(newIds.stream().filter(file -> !oldIds.contains(file))
            .map(file -> attachmentName(names, file)).toList()));
        detail.set("removedFiles", json.valueToTree(oldIds.stream().filter(file -> !newIds.contains(file))
            .map(file -> attachmentName(names, file)).toList()));
        detail.put("orderChanged", !oldIds.equals(newIds));
        List<String> changes = humanChanges(id, before, after, oldFiles, newFiles, names, request);
        detail.set("changes", json.valueToTree(changes));
        event.setOperParam(summary(action, changes)); event.setDetail(detail.toString());
        operLogs.insert(event);
    }

    /** 保存草稿等事件写人话差异：文件名、刀模具体行、资料类型/展示名/备注、排序和负责人。 */
    private List<String> humanChanges(Long id, ObjectNode before, ObjectNode after,
                                      Map<Long, JsonNode> oldFiles, Map<Long, JsonNode> newFiles,
                                      Map<Long, String> names, RequestData request) {
        List<String> changes = new ArrayList<>();
        String beforeOwner = before.path("preparedByName").asText("");
        String afterOwner = after.path("preparedByName").asText("");
        if (!Objects.equals(beforeOwner, afterOwner))
            changes.add("制定负责人：" + blankText(beforeOwner) + " → " + blankText(afterOwner));

        Long oldStructure = numberOrNull(before.get("structureFileId"));
        Long newStructure = numberOrNull(after.get("structureFileId"));
        if (!Objects.equals(oldStructure, newStructure))
            changes.add("结构图：" + attachmentName(names, oldStructure) + " → " + attachmentName(names, newStructure));

        changes.addAll(projectMaterialChanges(before, after));
        changes.addAll(dieLocationChanges(id, before, after, request));
        addSpecFieldChanges(changes, before, after);
        addAttachmentChanges(changes, oldFiles, newFiles, names);

        String oldVersion = textOf(before, "versionNo"), newVersion = textOf(after, "versionNo");
        if (!oldVersion.isBlank() && !oldVersion.equals(newVersion)) changes.add("版本号：" + oldVersion + " → " + blankText(newVersion));
        String oldStatus = textOf(before, "status"), newStatus = textOf(after, "status");
        if (!Objects.equals(oldStatus, newStatus)) changes.add("版本状态：" + blankText(oldStatus) + " → " + blankText(newStatus));
        boolean oldFinalized = before.hasNonNull("finalizedVersionId"), newFinalized = after.hasNonNull("finalizedVersionId");
        if (oldFinalized != newFinalized)
            changes.add(newFinalized ? "状态：制定中 → 已定版" : "状态：已定版 → 制定中");
        return changes;
    }

    private List<String> dieLocationChanges(Long id, ObjectNode before, ObjectNode after, RequestData request) {
        List<String> changes = new ArrayList<>();
        JsonNode oldDie = before.path("dieLocation"), newDie = after.path("dieLocation");
        if (oldDie.isObject() || newDie.isObject()) {
            Map<String, String> labels = dieRowLabels(request);
            java.util.Set<String> keys = new java.util.TreeSet<>();
            oldDie.fieldNames().forEachRemaining(keys::add);
            newDie.fieldNames().forEachRemaining(keys::add);
            for (String key : keys) {
                String oldValue = oldDie.path(key).asText(""), newValue = newDie.path(key).asText("");
                if (Objects.equals(oldValue, newValue)) continue;
                if (oldValue.isBlank() && newValue.isBlank()) continue;
                changes.add("刀模位置·" + labels.getOrDefault(key, key) + "：" + blankText(oldValue) + " → " + blankText(newValue));
            }
        }
        String oldText = textOf(before, "dieLocationText"), newText = textOf(after, "dieLocationText");
        if (!Objects.equals(oldText, newText))
            changes.add("刀模位置（旧版文本）：" + abbreviate(oldText) + " → " + abbreviate(newText));
        return changes;
    }

    private void addSpecFieldChanges(List<String> changes, ObjectNode before, ObjectNode after) {
        addTextChange(changes, "工程要求", textOf(before, "engineeringRequirements"), textOf(after, "engineeringRequirements"));
        String oldColor = textOf(before, "requirementsColor"), newColor = textOf(after, "requirementsColor");
        if (!Objects.equals(oldColor, newColor)) changes.add("要求文字颜色：" + colorLabel(oldColor) + " → " + colorLabel(newColor));
        addTextChange(changes, "发行单位", textOf(before, "issueUnit"), textOf(after, "issueUnit"));
        addTextChange(changes, "发行日期", textOf(before, "issueDate"), textOf(after, "issueDate"));
        for (String key : EMBOSS_ORDER) {
            String oldValue = before.path("emboss").path(key).asText("");
            String newValue = after.path("emboss").path(key).asText("");
            if (!Objects.equals(oldValue, newValue))
                changes.add("凹凸条件·" + EMBOSS_LABELS.get(key) + "：" + blankText(oldValue) + " → " + blankText(newValue));
        }
        String changeSummary = changeListDiff(before, after);
        if (!changeSummary.isBlank()) changes.add(changeSummary);
    }

    private void addAttachmentChanges(List<String> changes, Map<Long, JsonNode> oldFiles,
                                      Map<Long, JsonNode> newFiles, Map<Long, String> names) {
        List<Long> oldIds = new ArrayList<>(oldFiles.keySet()), newIds = new ArrayList<>(newFiles.keySet());
        List<Long> added = newIds.stream().filter(file -> !oldFiles.containsKey(file)).toList();
        List<Long> removed = oldIds.stream().filter(file -> !newFiles.containsKey(file)).toList();
        if (!added.isEmpty()) changes.add("附件新增：" + nameList(added, names));
        if (!removed.isEmpty()) changes.add("附件移除：" + nameList(removed, names));
        List<Long> oldCommon = oldIds.stream().filter(newFiles::containsKey).toList();
        List<Long> newCommon = newIds.stream().filter(oldFiles::containsKey).toList();
        if (!oldCommon.equals(newCommon))
            changes.add("附件顺序：" + nameList(oldCommon, names) + " → " + nameList(newCommon, names));
        for (Long fileId : newCommon) {
            JsonNode oldFile = oldFiles.get(fileId), newFile = newFiles.get(fileId);
            String name = attachmentName(names, fileId);
            String oldType = oldFile.path("documentType").asText(""), newType = newFile.path("documentType").asText("");
            if (!Objects.equals(oldType, newType))
                changes.add("附件「" + name + "」资料类型修改：" + typeLabel(oldType) + " → " + typeLabel(newType));
            String oldDisplay = oldFile.path("displayName").asText(""), newDisplay = newFile.path("displayName").asText("");
            if (Objects.equals(oldType, newType) && !Objects.equals(oldDisplay, newDisplay))
                changes.add("附件「" + name + "」展示名称：" + blankText(oldDisplay) + " → " + blankText(newDisplay));
            String oldRemark = oldFile.path("remark").asText(""), newRemark = newFile.path("remark").asText("");
            if (!Objects.equals(oldRemark, newRemark))
                changes.add("附件「" + name + "」备注：" + blankText(oldRemark) + " → " + blankText(newRemark));
            boolean oldPrint = oldFile.path("print").asBoolean(true), newPrint = newFile.path("print").asBoolean(true);
            if (oldPrint != newPrint)
                changes.add("附件「" + name + "」打印：" + (oldPrint ? "是" : "否") + " → " + (newPrint ? "是" : "否"));
        }
    }

    private Map<Long, JsonNode> attachmentEntries(ObjectNode spec) {
        Map<Long, JsonNode> entries = new java.util.LinkedHashMap<>();
        for (JsonNode item : spec.path("draftAttachments")) {
            if (item.path("attachmentId").isNumber()) entries.put(item.path("attachmentId").asLong(), item);
        }
        return entries;
    }

    private Map<Long, String> attachmentNames(Map<Long, JsonNode> oldFiles, Map<Long, JsonNode> newFiles) {
        Map<Long, String> names = new java.util.LinkedHashMap<>();
        for (Map<Long, JsonNode> entries : List.of(oldFiles, newFiles)) {
            entries.forEach((id, item) -> {
                String label = item.path("displayName").asText("");
                if (label.isBlank()) label = item.path("fileName").asText("");
                if (!label.isBlank()) names.putIfAbsent(id, label);
            });
        }
        java.util.Set<Long> missing = new java.util.LinkedHashSet<>();
        for (Long id : oldFiles.keySet()) if (!names.containsKey(id)) missing.add(id);
        for (Long id : newFiles.keySet()) if (!names.containsKey(id)) missing.add(id);
        if (!missing.isEmpty() && attachments != null) {
            try {
                for (SysAttachment file : attachments.selectBatchIds(missing)) {
                    if (file.getId() != null && file.getFileName() != null && !file.getFileName().isBlank())
                        names.putIfAbsent(file.getId(), file.getFileName());
                }
            } catch (Exception ignored) {
                // 文件名补不到时用附件 ID 兜底，不阻断业务保存。
            }
        }
        return names;
    }

    private String attachmentName(Map<Long, String> names, Long id) {
        if (id == null) return "未设置";
        String name = names.get(id);
        return name == null || name.isBlank() ? "附件 " + id : name;
    }

    private String nameList(List<Long> ids, Map<Long, String> names) {
        if (ids == null || ids.isEmpty()) return "（无）";
        List<String> namesList = ids.stream().limit(20).map(id -> "「" + attachmentName(names, id) + "」").toList();
        return String.join("、", namesList) + (ids.size() > 20 ? " 等 " + ids.size() + " 个" : "");
    }

    private Map<String, String> dieRowLabels(RequestData request) {
        Map<String, String> labels = new java.util.HashMap<>();
        try {
            ProductFullVO full = request.full();
            if (full == null || full.getBom() == null || full.getBom().getItems() == null) return labels;
            for (var item : full.getBom().getItems()) {
                String base = item.getMaterialName() == null || item.getMaterialName().isBlank()
                    ? textOf(item.getMaterialCode()) : item.getMaterialName();
                String extra = java.util.stream.Stream.of(item.getLayer(), item.getProcessName())
                    .filter(value -> value != null && !value.isBlank()).reduce((a, b) -> a + " / " + b).orElse("");
                String label = extra.isBlank() ? base : base + "（" + extra + "）";
                labels.putIfAbsent(textOf(item.getMaterialCode()) + "|" + textOf(item.getLayer()) + "|"
                    + textOf(item.getProcessName()), label);
            }
        } catch (Exception ignored) {
            // BOM 不可读时用行键兜底，仍能定位到具体行。
        }
        return labels;
    }

    private String changeListDiff(ObjectNode before, ObjectNode after) {
        List<String> oldSignatures = changeSignatures(before), newSignatures = changeSignatures(after);
        if (oldSignatures.equals(newSignatures)) return "";
        List<String> oldLabels = changeLabels(before), newLabels = changeLabels(after);
        List<String> parts = new ArrayList<>();
        int common = Math.min(oldSignatures.size(), newSignatures.size());
        for (int i = 0; i < common && parts.size() < 5; i++) {
            if (Objects.equals(oldSignatures.get(i), newSignatures.get(i))) continue;
            parts.add("第" + (i + 1) + "条 " + blankText(oldLabels.get(i)) + " → " + blankText(newLabels.get(i)));
        }
        for (int i = common; i < newSignatures.size() && parts.size() < 5; i++)
            parts.add("新增「" + abbreviate(newLabels.get(i)) + "」");
        for (int i = common; i < oldSignatures.size() && parts.size() < 5; i++)
            parts.add("删除「" + abbreviate(oldLabels.get(i)) + "」");
        return parts.isEmpty() ? "" : "变更记录：" + String.join("；", parts);
    }

    private List<String> changeSignatures(ObjectNode spec) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : spec.path("changes")) {
            values.add(item.path("date").asText("") + "|" + item.path("text").asText("") + "|"
                + item.path("print").asBoolean(true) + "|" + item.path("reason").asText("") + "|"
                + item.path("color").asText(""));
        }
        return values;
    }

    private List<String> changeLabels(ObjectNode spec) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : spec.path("changes")) {
            String date = item.path("date").asText("");
            values.add((date.isBlank() ? "" : date + " ") + item.path("text").asText(""));
        }
        return values;
    }

    private void addTextChange(List<String> changes, String label, String before, String after) {
        if (!Objects.equals(before, after))
            changes.add(label + "：" + abbreviate(before) + " → " + abbreviate(after));
    }

    private String typeLabel(String type) {
        if (type == null || type.isBlank()) return "未分类";
        try {
            String label = docTypes == null ? null : docTypes.labelOf(type);
            return label == null || label.isBlank() ? type : label;
        } catch (Exception e) {
            return type;
        }
    }

    private String colorLabel(String value) {
        if (value == null || value.isBlank()) return "默认";
        return COLOR_LABELS.getOrDefault(value, value);
    }

    private String summary(String action, List<String> changes) {
        String body = changes == null || changes.isEmpty() ? "" : "：" + String.join("；", changes);
        String text = action + body;
        return text.length() > 1000 ? text.substring(0, 1000) + "…" : text;
    }

    private String textOf(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("");
    }

    private String textOf(String value) { return value == null ? "" : value; }

    private String blankText(String value) { return value == null || value.isBlank() ? "（空）" : value; }

    private String abbreviate(String value) {
        if (value == null || value.isBlank()) return "（空）";
        String oneLine = value.replaceAll("\\s+", " ").trim();
        return oneLine.length() > 200 ? oneLine.substring(0, 200) + "…" : oneLine;
    }

    private Long numberOrNull(JsonNode value) {
        return value == null || value.isNull() || !value.isNumber() ? null : value.asLong();
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode savePrintRemarks(Long id, PrintSpecRemarksDTO dto) {
        requireDraftRow(id);
        String oldRaw = raw(lock(id));
        checkRevision(dto.getRevision(), oldRaw);
        requireOwner(parse(oldRaw));
        if (dto.getRemarks().keySet().stream().anyMatch(key -> PRINT_GROUPS.stream().noneMatch(group -> group.getCode().equals(key))))
            throw new BusinessException("仅支持面板、上线、下线的整组印刷备注");
        ObjectNode next = parse(oldRaw);
        ObjectNode remarks = json.createObjectNode();
        List<String> changes = new ArrayList<>();
        var fields = json.createArrayNode();
        for (ProcessCategoryEnum group : PRINT_GROUPS) {
            String key = group.getCode();
            String before = next.path("printRemarks").path(key).asText("");
            String after = dto.getRemarks().getOrDefault(key, "");
            remarks.put(key, after);
            if (!Objects.equals(before, after)) {
                String label = group.getLabel() + "印刷整组备注";
                changes.add(label + "：" + (before.isEmpty() ? "（空）" : before) + " → " + (after.isEmpty() ? "（空）" : after));
                fields.addObject().put("field", "printRemarks." + key).put("label", label).put("before", before).put("after", after);
            }
        }
        if (changes.isEmpty()) return response(id, oldRaw);
        next.set("printRemarks", remarks);
        beginEdit(parse(oldRaw), next);
        next.remove(List.of("confirmedBy", "confirmedAt", "confirmedSource"));
        mapper.write(id, next.toString());
        SysOperLog log = new SysOperLog();
        log.setModule("印刷规范");
        log.setBusinessType(BusinessType.UPDATE.getCode());
        log.setBizType("product");
        log.setBizId(id.toString());
        log.setAction(LogActions.PRINT_SPEC_REMARKS_EDIT);
        log.setOperUrl("/product/" + id + "/work-spec/print-remarks");
        log.setOperParam("修改 " + changes.size() + " 组印刷备注");
        ObjectNode detail = parse(OperLogDetailBuilder.changes(changes));
        detail.set("fields", fields);
        log.setDetail(detail.toString());
        log.setUserId(SecurityUtils.getUserId());
        log.setUsername(SecurityUtils.getUsername());
        log.setRealName(SecurityUtils.getRealName());
        log.setCreateTime(LocalDateTime.now());
        log.setStatus(YesNoEnum.YES.getCode());
        // 与备注同事务，写日志失败即回滚，不走可丢失的异步通道。
        operLogs.insert(log);
        return response(id, afterWrite(id, next.toString()));
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode saveCustomerPrint(Long id, String revision, List<Long> attachmentIds) {
        requireDraftRow(id);
        RequestData request = new RequestData(id);
        String previous = raw(lock(id));
        checkRevision(revision, previous);
        ObjectNode before = parse(previous);
        requireOwner(before);
        Set<Long> valid = new HashSet<>();
        for (Map<String, Object> row : customerDocuments.list(id)) {
            Object value = row.get("id");
            if (value instanceof Number number) valid.add(number.longValue());
        }
        List<Long> selected = attachmentIds == null ? List.of()
                : attachmentIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        for (Long attachmentId : selected)
            if (!valid.contains(attachmentId)) throw new BusinessException("客供资料不存在或不属于该产品");
        ObjectNode next = before.deepCopy();
        var array = next.putArray("customerPrintAttachmentIds");
        selected.forEach(array::add);
        if (before.path("customerPrintAttachmentIds").equals(array)) return response(id, previous, request);
        beginEdit(before, next);
        next.remove(List.of("confirmedBy", "confirmedAt", "confirmedSource"));
        mapper.write(id, next.toString());
        recordOperation(id, "保存客供资料定版打印选择", before, next, request);
        return response(id, afterWrite(id, next.toString()), request);
    }

    /**
     * 工程图片页就地改附件元数据（任务码 dev-20261211-022）：只动当前草稿清单里的这一行。
     * 打印只改清单标记；资料类型同时更新引用（展示名按作业规范自动命名规则重排），避免清单与引用类型不一致。
     * 不经过整单保存，避免图片页覆盖正文；权限沿用图片维护（engineering:drawing:edit）或制定负责人。
     */
    @Transactional(rollbackFor = Exception.class)
    public ObjectNode saveImageAttachmentMeta(Long id, Long attachmentId, String documentType, Boolean print) {
        return AttachmentRefOperationLogRecorder.withModule(WORK_SPEC_MODULE,
                () -> doSaveImageAttachmentMeta(id, attachmentId, documentType, print));
    }

    private ObjectNode doSaveImageAttachmentMeta(Long id, Long attachmentId, String documentType, Boolean print) {
        if (attachmentId == null || attachmentId <= 0) throw new BusinessException("请选择工程图片");
        if (documentType == null && print == null) throw new BusinessException("没有需要保存的修改");
        requireDraftRow(id);
        RequestData request = new RequestData(id);
        String previous = raw(lock(id));
        ObjectNode before = parse(previous);
        // 与作业规范保存同口径：待审核期间草稿只读，已定版需先升级。
        if (before.hasNonNull("pendingVersionId"))
            throw new BusinessException("作业规范已提交审核，审核通过前不能修改草稿附件");
        boolean imageMaintenance = cn.dev33.satoken.stp.StpUtil.hasPermission("engineering:drawing:edit");
        if (imageMaintenance) {
            if (before.hasNonNull("finalizedVersionId")) throw new BusinessException("作业规范已定版，请先升级新版本");
        } else requireOwner(before);
        ObjectNode next = before.deepCopy();
        ObjectNode entry = null;
        for (JsonNode item : next.path("draftAttachments"))
            if (item.isObject() && item.path("attachmentId").asLong() == attachmentId) {
                entry = (ObjectNode) item;
                break;
            }
        if (entry == null) throw new BusinessException("该图片不在作业规范草稿附件清单中");
        boolean changed = false;
        if (documentType != null) {
            String type = documentType.trim();
            if (type.isEmpty()) throw new BusinessException("请选择资料类型");
            if (!Objects.equals(type, entry.path("documentType").asText(""))) {
                if (mapper.engineeringType(type) == 0) throw new BusinessException("工程图集只能使用工程技术资料类型");
                SysAttachmentRef ref = workSpecDraftRef(id, attachmentId);
                if (ref == null) throw new BusinessException("该图片不在作业规范草稿中");
                AttachmentRefMetadataDTO meta = new AttachmentRefMetadataDTO();
                meta.setDocumentType(type);
                meta.setRemark(ref.getRemark());
                meta.setSortOrder(ref.getSortOrder());
                // 图片维护入口只有 engineering:drawing:edit：复用保存草稿的上下文，不额外放宽其它来源权限。
                boolean contextStarted = imageMaintenance
                        && !com.jjx.common.context.ImageMaintenanceContext.active();
                if (contextStarted) com.jjx.common.context.ImageMaintenanceContext.begin();
                try {
                    draftRefs.updateAutoNamed(ref.getId(), meta);
                } finally {
                    if (contextStarted) com.jjx.common.context.ImageMaintenanceContext.end();
                }
                entry.put("documentType", type);
                changed = true;
            }
        }
        if (print != null) {
            boolean nextPrint = print;
            boolean oldPrint = entry.path("print").asBoolean(true);
            if (oldPrint != nextPrint) {
                if (nextPrint) {
                    SysAttachment file = attachments.selectActiveForUpdate(attachmentId);
                    if (file == null) throw new BusinessException("附件不存在或已删除");
                    if (!previewable(file)) throw new BusinessException("打印清单只能选择图片或PDF");
                }
                entry.put("print", nextPrint);
                changed = true;
            }
        }
        if (!changed) return response(id, previous, request);
        beginEdit(before, next);
        // 类型变化会重排展示名；清单中的展示名缓存按引用结果刷新，避免与引用不一致。
        Map<Long, Map<String, Object>> files = draftFilesById(id);
        request.draftFiles(files);
        syncDraftAttachmentNames(next, files);
        mapper.write(id, next.toString());
        recordOperation(id, "修改工程图片资料", before, next, request);
        return response(id, afterWrite(id, next.toString()), request);
    }

    /** 当前草稿清单对应的 work_spec 引用；历史 product 引用不在图片页就地维护范围。 */
    private SysAttachmentRef workSpecDraftRef(Long productId, Long attachmentId) {
        List<SysAttachmentRef> refs = attachmentRefs.selectList(new QueryWrapper<SysAttachmentRef>()
                .eq("attachment_id", attachmentId).eq("source_type", "work_spec").eq("source_id", productId)
                .orderByAsc("id"));
        return refs.stream().filter(ref -> !"draft".equals(ref.getRefState())).findFirst().orElse(null);
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode saveColorCheck(Long id, ColorCheckDTO dto) {
        requireDraftRow(id);
        String oldRaw = raw(lock(id));
        checkRevision(dto.getRevision(), oldRaw);
        requireOwner(parse(oldRaw));
        for (String key : dto.getItems().keySet())
            if (!ColorCheckItemEnum.codes().contains(key)) throw new BusinessException("未知的分色检查项");
        ObjectNode next = parse(oldRaw);
        ObjectNode before = next.path("colorCheck").isObject() ? (ObjectNode) next.path("colorCheck") : json.createObjectNode();
        ObjectNode items = json.createObjectNode();
        List<String> changes = new ArrayList<>();
        var fields = json.createArrayNode();
        String operator = SecurityUtils.getUsername();
        String now = LocalDateTime.now().toString();
        // 固定按声明顺序遍历，保证无修改时不产生伪变更。
        for (Map.Entry<String, String> entry : ColorCheckItemEnum.labels().entrySet()) {
            String key = entry.getKey();
            ColorCheckDTO.Item input = dto.getItems().get(key);
            String result = input == null || input.getResult() == null ? "" : input.getResult().trim();
            String reason = input == null || input.getReason() == null ? "" : input.getReason().trim();
            if (!ColorCheckResultEnum.isValid(result)) throw new BusinessException("分色检查结论不合法");
            if (ColorCheckResultEnum.INCORRECT.getCode().equals(result) && reason.isEmpty())
                throw new BusinessException("选择“错误”的检查项必须填写原因");
            if (!ColorCheckResultEnum.INCORRECT.getCode().equals(result)) reason = "";
            String oldResult = before.path("items").path(key).path("result").asText("");
            String oldReason = before.path("items").path(key).path("reason").asText("");
            ObjectNode node = items.putObject(key);
            node.put("result", result);
            node.put("reason", reason);
            if (!result.isEmpty()) { node.put("by", operator); node.put("at", now); }
            if (!Objects.equals(oldResult, result) || !Objects.equals(oldReason, reason)) {
                String label = entry.getValue();
                changes.add(label + "：" + colorSummary(oldResult, oldReason) + " → " + colorSummary(result, reason));
                fields.addObject().put("field", "colorCheck." + key).put("label", label)
                        .put("before", colorSummary(oldResult, oldReason)).put("after", colorSummary(result, reason));
            }
        }
        if (changes.isEmpty()) return response(id, oldRaw);
        ObjectNode colorCheck = json.createObjectNode();
        colorCheck.set("items", items);
        colorCheck.put("updatedBy", operator);
        colorCheck.put("updatedAt", now);
        next.set("colorCheck", colorCheck);
        beginEdit(parse(oldRaw), next);
        next.remove(List.of("confirmedBy", "confirmedAt", "confirmedSource"));
        mapper.write(id, next.toString());
        SysOperLog log = new SysOperLog();
        log.setModule("规范分色检查表");
        log.setBusinessType(BusinessType.UPDATE.getCode());
        log.setBizType("product");
        log.setBizId(id.toString());
        log.setAction(LogActions.WORK_SPEC_COLOR_CHECK_EDIT);
        log.setOperUrl("/product/" + id + "/work-spec/color-check");
        log.setOperParam("修改 " + changes.size() + " 项分色检查");
        ObjectNode detail = parse(OperLogDetailBuilder.changes(changes));
        detail.set("fields", fields);
        log.setDetail(detail.toString());
        log.setUserId(SecurityUtils.getUserId());
        log.setUsername(SecurityUtils.getUsername());
        log.setRealName(SecurityUtils.getRealName());
        log.setCreateTime(LocalDateTime.now());
        log.setStatus(YesNoEnum.YES.getCode());
        // 与检查结果同事务，写日志失败即回滚，不走可丢失的异步通道。
        operLogs.insert(log);
        return response(id, afterWrite(id, next.toString()));
    }

    private String colorSummary(String result, String reason) {
        String text = ColorCheckResultEnum.label(result);
        return reason.isEmpty() ? text : text + "：" + reason;
    }

    public ObjectNode printRemarksHistory(Long id, Long before) {
        if (mapper.exists(id) == 0) throw new BusinessException("产品不存在");
        var rows = mapper.printRemarksHistory(id.toString(), before, LogActions.PRINT_SPEC_REMARKS_EDIT, YesNoEnum.YES.getCode());
        ObjectNode result = json.createObjectNode();
        var items = result.putArray("items");
        for (var row : rows.subList(0, Math.min(50, rows.size()))) {
            ObjectNode item = items.addObject();
            item.put("id", ((Number) row.get("id")).longValue());
            item.put("operatorName", Objects.toString(row.get("operatorName"), ""));
            item.put("changedAt", Objects.toString(row.get("changedAt"), ""));
            item.set("fields", parse(Objects.toString(row.get("detail"), "{}")).path("fields"));
        }
        if (rows.size() > 50) result.put("nextBefore", ((Number) rows.get(49).get("id")).longValue());
        return result;
    }

    private void preserveProjectMaterials(String previous, ObjectNode next) {
        ObjectNode old = parse(previous);
        if ((!next.has("projectMaterials") || next.path("projectMaterials").isNull()) && old.hasNonNull("projectMaterials"))
            next.set("projectMaterials", old.get("projectMaterials").deepCopy());
        else if (next.path("projectMaterials").isNull()) next.remove("projectMaterials");
        if (old.has("projectMaterialsAcknowledgements")) next.set("projectMaterialsAcknowledgements", old.get("projectMaterialsAcknowledgements").deepCopy());
    }

    /** 按 key 记录的 JSON 对象：本次未传或 null 沿用旧内容，显式 {} 才清空，旧内容也没有时不写 null 键（dev-20261209-027）。 */
    private static final List<String> JSON_OBJECT_FIELDS = List.of("dieRefs", "dieRowRefs", "notApplicable");

    private void preserveJsonObjects(ObjectNode old, ObjectNode next) {
        for (String key : JSON_OBJECT_FIELDS) {
            JsonNode incoming = next.get(key);
            if (incoming != null && !incoming.isNull()) continue;
            if (old.hasNonNull(key)) next.set(key, old.get(key).deepCopy());
            else next.remove(key);
        }
    }

    /** 仅转换副本，不回写历史快照。旧平铺只合并连续同项目，重复项目重新编号。 */
    public static JsonNode normalizeProjectMaterials(JsonNode input) {
        if (input == null || !input.isArray()) return input;
        var groups = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        Map<String, Integer> counts = new java.util.HashMap<>();
        ObjectNode active = null; String previous = null;
        for (JsonNode row : input) {
            boolean nested = row.has("materials");
            String name = row.path(nested ? "projectName" : "processName").asText("");
            String key = row.path("processId").asText("") + "|" + name;
            if (active == null || name.isBlank() || !key.equals(previous)) {
                int number = counts.merge(key, 1, Integer::sum);
                active = groups.addObject();
                active.put("groupKey", key + "|" + number);
                if (row.hasNonNull("processId")) active.set("processId", row.get("processId"));
                active.put("projectName", name);
                active.put("projectIcon", row.path(nested ? "projectIcon" : "icon").asText(""));
                active.put("groupNo", number);
                active.putArray("materials");
            }
            if (nested) {
                if (!row.path("materials").isArray()) throw new BusinessException("项目组 materials 必须是数组");
                for (JsonNode material : row.path("materials")) active.withArray("materials").add(material.deepCopy());
            } else {
                if (!(row instanceof ObjectNode)) throw new BusinessException("项目材料行格式错误");
                ObjectNode material = ((ObjectNode) row).deepCopy();
                material.remove(List.of("processId", "processName", "icon"));
                active.withArray("materials").add(material);
            }
            previous = key;
        }
        return groups;
    }

    /**
     * 当前显示材料中未关联刀模的行数：已建立项目材料按行级/组级引用统计；
     * 未建立项目材料时按 BOM 回退行统计，仅用于定版提示。
     */
    public int missingDieRows(Long productId, JsonNode spec) {
        JsonNode groups = spec.path("projectMaterials");
        if (groups.isArray()) {
            if (groups.isEmpty()) return 0;
            JsonNode rowRefs = spec.path("dieRowRefs");
            JsonNode groupRefs = spec.path("dieRefs");
            int missing = 0;
            for (JsonNode group : groups) {
                String groupKey = group.path("groupKey").asText("").trim();
                if (groupKey.isBlank())
                    groupKey = group.path("processId").asText("").trim() + "|"
                            + group.path("projectName").asText("").trim() + "|"
                            + group.path("groupNo").asText("").trim();
                boolean groupLinked = hasDieRef(groupRefs.get(groupKey));
                JsonNode rows = group.path("materials");
                if (!rows.isArray()) continue;
                for (JsonNode row : rows) {
                    if (groupLinked) continue;
                    if (!hasDieRef(rowRefs.get(dieRowKey(row)))) missing++;
                }
            }
            return missing;
        }
        if (productId == null) return 0;
        ProductFullVO full = requireProduct(productId);
        if (full == null || full.getBom() == null || full.getBom().getItems() == null) return 0;
        List<JsonNode> rows = new ArrayList<>();
        collectMaterialRows(json.valueToTree(full.getBom()).path("items"), rows);
        JsonNode rowRefs = spec.path("dieRowRefs");
        int missing = 0;
        for (JsonNode row : rows) if (!hasDieRef(rowRefs.get(dieRowKey(row)))) missing++;
        return missing;
    }

    private String dieRowKey(JsonNode row) {
        return row.path("materialCode").asText("").trim() + "|"
                + row.path("layer").asText("").trim() + "|"
                + row.path("processName").asText("").trim();
    }

    private boolean hasDieRef(JsonNode ref) {
        return ref != null && ref.isObject()
                && (ref.path("dieId").asLong(0) > 0 || !ref.path("dieNo").asText("").isBlank());
    }

    private List<JsonNode> projectMaterialRows(JsonNode groups) {
        List<JsonNode> rows = new ArrayList<>();
        for (JsonNode group : groups) group.path("materials").forEach(rows::add);
        return rows;
    }

    private static final List<String> MATERIAL_BOM_FIELDS = List.of("materialId", "materialCode", "materialName", "processId", "processName", "specification", "quantity", "unit", "moduleQty", "baseQty", "split", "widthMm", "lengthMm");

    public ObjectNode materialBomSource(JsonNode row) {
        ObjectNode result = json.createObjectNode();
        for (String key : MATERIAL_BOM_FIELDS) {
            JsonNode value = row.path(key);
            result.put(key, value.isNumber() ? value.decimalValue().stripTrailingZeros().toPlainString() : value.asText(""));
        }
        return result;
    }

    private void collectMaterialRows(JsonNode rows, List<JsonNode> target) {
        for (JsonNode row : rows) {
            target.add(row);
            collectMaterialRows(row.path("children"), target);
        }
    }

    private boolean sameMaterial(JsonNode a, JsonNode b) {
        String code = a.path("materialCode").asText("");
        if (!code.isBlank()) return code.equals(b.path("materialCode").asText(""))
            && (!a.hasNonNull("materialId") || a.path("materialId").asText().equals(b.path("materialId").asText()));
        return a.hasNonNull("materialId") && a.path("materialId").asText().equals(b.path("materialId").asText());
    }

    public ObjectNode checkProjectMaterialsInput(Long id, ProductWorkSpecDTO input) {
        return inspectProjectMaterials(id, json.valueToTree(input.getProjectMaterials()));
    }

    /** 工作态检查；历史定版快照不调用当前 BOM 校验。 */
    public ObjectNode inspectProjectMaterials(Long id, JsonNode materials) {
        return inspectProjectMaterials(id, materials, null);
    }

    private ObjectNode inspectProjectMaterials(Long id, JsonNode materials, ProductFullVO loaded) {
        ObjectNode result = json.createObjectNode();
        var errors = result.putArray("errors");
        var warnings = result.putArray("warnings");
        if (materials == null || materials.isNull()) return result;
        if (!materials.isArray() || materials.size() > 1000) throw new BusinessException("项目材料必须是最多1000条的有序清单");
        materials = normalizeProjectMaterials(materials);
        List<JsonNode> rows = projectMaterialRows(materials);
        if (rows.size() > 1000) throw new BusinessException("项目材料最多1000条");
        for (JsonNode group : materials) {
            if (!group.path("materials").isArray() || group.path("materials").isEmpty()) errors.add("项目组必须包含材料");
        }
        List<JsonNode> bom = new ArrayList<>();
        var full = loaded != null ? loaded : requireProduct(id);
        collectMaterialRows(json.<JsonNode>valueToTree(full.getBom()).path("items"), bom);
        var sources = result.putArray("bomSources");
        bom.forEach(row -> sources.add(materialBomSource(row)));
        List<String> missing = new ArrayList<>();
        for (JsonNode row : bom) {
            boolean found = false;
            for (JsonNode item : rows) if (sameMaterial(item, row)) { found = true; break; }
            if (!found) missing.add(row.path("materialName").asText(row.path("materialCode").asText()));
        }
        if (!missing.isEmpty()) warnings.add("当前 BOM 有 " + missing.size() + " 项材料未纳入项目材料：" + String.join("、", missing));
        int i = 0;
        for (JsonNode item : rows) {
            i++;
            final JsonNode current = item;
            var matches = bom.stream().filter(row -> sameMaterial(current, row)).toList();
            String label = "项目材料第 " + i + " 行「" + item.path("materialName").asText("") + "」";
            if (matches.isEmpty()) errors.add(label + "：BOM已移除或不在当前 BOM 中，请删除或替换");
            if (!item.isObject() || (item.hasNonNull("params") && (!item.path("params").isTextual() || item.path("params").asText().length() > 500)))
                errors.add(label + "：params 必须为500字以内的纯文本");
            if (item.path("materialName").asText("").isBlank() || !item.path("quantity").isNumber()
                    || item.path("quantity").decimalValue().signum() <= 0)
                errors.add(label + "：材料名称和大于0的用量必填");
            if (item.hasNonNull("sourceBom") && !matches.isEmpty()
                    && matches.stream().noneMatch(row -> materialBomSource(row).equals(item.get("sourceBom"))))
                warnings.add(label + "：BOM 内容已变化；保留项目材料当前内容，不自动覆盖");
        }
        result.put("token", digest(canonicalMaterialJson(sources).toString() + canonicalMaterialJson(materials).toString()));
        return result;
    }

    private JsonNode canonicalMaterialJson(JsonNode node) {
        if (node.isObject()) {
            ObjectNode result = json.createObjectNode();
            var keys = new java.util.TreeSet<String>(); node.fieldNames().forEachRemaining(keys::add);
            for (String key : keys) result.set(key, canonicalMaterialJson(node.get(key)));
            return result;
        }
        if (node.isArray()) {
            var result = json.createArrayNode(); node.forEach(item -> result.add(canonicalMaterialJson(item))); return result;
        }
        if (node.isNumber()) return json.getNodeFactory().textNode(node.decimalValue().stripTrailingZeros().toPlainString());
        return node;
    }

    /**
     * 与前端 `@/utils/materialSpec.composeMaterialSpec` 同一判定顺序（dev-20261026-009）；
     * 只在定版副本上固化生效文本，前端正文/打印同源。
     */
    public String projectMaterialParams(JsonNode row) {
        String override = row.path("params").asText("");
        if (!override.isEmpty()) return override;
        var width = row.path("widthMm").decimalValue(); var length = row.path("lengthMm").decimalValue();
        boolean hasSize = width.signum() > 0 && length.signum() > 0;
        String specification = hasSize
            ? decimalText(width) + "*" + decimalText(length) + "mm" : row.path("specification").asText("").trim();
        // 规格纯零值按空处理，避免定版写出 0=1PCS（同前端 dev-20261023-010 口径）。
        if (!hasSize && specification.matches("0+(?:\\.0+)?")) specification = "";
        String split = row.path("split").asText("").trim();
        String moduleText = row.path("moduleQty").isNull() || row.path("moduleQty").isMissingNode()
            ? "" : row.path("moduleQty").asText("").trim();
        boolean moduleMissing = moduleText.isEmpty();
        java.math.BigDecimal module = java.math.BigDecimal.ZERO;
        if (!moduleMissing) {
            try { module = new java.math.BigDecimal(moduleText); }
            catch (NumberFormatException e) { moduleMissing = true; }
        }
        String unit = row.path("unit").asText("").toUpperCase(java.util.Locale.ROOT);
        boolean piece = "PCS".equals(unit) || "个".equals(unit);
        var base = row.path("baseQty").decimalValue();
        var baseQty = base.signum() > 0 ? base : java.math.BigDecimal.ONE;
        // ① 计件材料：规格 + N个/PCS（无尺寸、无跳距、模数=1）
        if (piece && !moduleMissing && module.compareTo(java.math.BigDecimal.ONE) == 0
            && split.isEmpty() && width.signum() <= 0 && length.signum() <= 0)
            return specification + decimalText(baseQty.divide(module, 4, java.math.RoundingMode.HALF_UP)) + "个/PCS";
        String suffix = module.signum() > 0 ? "=" + decimalText(module) + "PCS" : "";
        // ② 卷料/拼版：规格(+跳距)=模数PCS
        if (!split.isEmpty()) return specification + "跳" + split + suffix;
        if (!specification.isEmpty()) return specification + suffix;
        // ③ 无规格的计件兜底：基数=1 且模数为空或 0<模数<1（同 BOM 打印 dev-20261022-020）
        if (piece && baseQty.compareTo(java.math.BigDecimal.ONE) == 0
            && (moduleMissing || (module.signum() > 0 && module.compareTo(java.math.BigDecimal.ONE) < 0)))
            return "1个/PCS";
        return "";
    }
    private String decimalText(java.math.BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }

    public void freezeProjectMaterials(ObjectNode snapshot) {
        if (snapshot.hasNonNull("projectMaterials")) snapshot.set("projectMaterials", normalizeProjectMaterials(snapshot.get("projectMaterials")));
        for (JsonNode row : projectMaterialRows(snapshot.path("projectMaterials"))) ((ObjectNode) row).put("params", projectMaterialParams(row));
        snapshot.remove(List.of("projectMaterialsCheck", "projectMaterialsAcknowledgements"));
    }

    private void checkProjectMaterials(Long id, ObjectNode spec, String acknowledgement, String action) {
        checkProjectMaterials(id, spec, acknowledgement, action, null);
    }
    private void checkProjectMaterials(Long id, ObjectNode spec, String acknowledgement, String action,
                                       ProductFullVO loaded) {
        ObjectNode check = inspectProjectMaterials(id, spec.get("projectMaterials"), loaded);
        if (!check.path("errors").isEmpty()) throw new BusinessException(check.path("errors").get(0).asText());
        if (check.path("warnings").isEmpty()) return;
        if (!Objects.equals(acknowledgement, check.path("token").asText()))
            throw new BusinessException(String.join("；", json.convertValue(check.path("warnings"), new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {})) + "；请确认后继续" );
        recordMaterialAcknowledgement(id, spec, check, action);
    }

    private void recordMaterialAcknowledgement(Long id, ObjectNode spec, ObjectNode check, String action) {
        ObjectNode event = json.createObjectNode();
        event.set("warnings", check.path("warnings"));
        event.put("action", action); event.put("operator", SecurityUtils.getDisplayName());
        event.put("at", LocalDateTime.now().toString());
        recordOperation(id, "项目材料提醒确认·" + action, json.createObjectNode(), event);
    }

    /** 供打印/定版入口使用；只记确认流水与校验令牌，不改项目材料。 */
    @Transactional(rollbackFor = Exception.class)
    public ObjectNode acknowledgeProjectMaterials(Long id, String revision, String token, String action) {
        if (!Set.of("打印", "定版").contains(action)) throw new BusinessException("未知项目材料操作");
        RequestData request = new RequestData(id);
        String raw = raw(lock(id)); checkRevision(revision, raw);
        ObjectNode data = parse(raw);
        if ("定版".equals(action)) requireOwner(data);
        checkProjectMaterials(id, data, token, action,
                data.hasNonNull("projectMaterials") ? request.full() : null);
        if ("定版".equals(action)) {
            ObjectNode ack = data.with("projectMaterialsAcknowledgements");
            ack.put(action, token + ":" + SecurityUtils.getUserId());
            mapper.write(id, data.toString());
        }
        return response(id, mapper.read(id), request);
    }

    public void requireProjectMaterialsAcknowledged(Long id, ObjectNode data, String action) {
        ObjectNode check = inspectProjectMaterials(id, data.get("projectMaterials"));
        if (!check.path("errors").isEmpty()) throw new BusinessException(check.path("errors").get(0).asText());
        if (!check.path("warnings").isEmpty() && !Objects.equals(data.path("projectMaterialsAcknowledgements").path(action).asText(), check.path("token").asText() + ":" + SecurityUtils.getUserId()))
            throw new BusinessException("项目材料与 BOM 有差异，请重新确认提醒后" + action);
    }

    private List<String> projectMaterialChanges(ObjectNode before, ObjectNode after) {
        List<String> result = new ArrayList<>();
        JsonNode old = before.path("projectMaterials"), next = after.path("projectMaterials");
        for (int i = 0; i < Math.max(old.size(), next.size()); i++) {
            JsonNode a = old.path(i), b = next.path(i);
            if (!a.equals(b)) result.add("项目材料第" + (i + 1) + "组（新增/移除/修改/排序）："
                + (a.isMissingNode() ? "（无）" : a.toString()) + " → " + (b.isMissingNode() ? "（无）" : b.toString()));
        }
        if (before.has("warnings") || after.has("warnings")) result.add("提醒确认：" + after.path("action").asText() + " " + after.path("warnings"));
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public ObjectNode confirm(Long id, String revision, String sourceRevision) {
        Map<String, Object> row = lock(id);
        RequestData request = new RequestData(id);
        String oldRaw = raw(row);
        checkRevision(revision, oldRaw);
        ObjectNode data = parse(oldRaw);
        requireOwner(data);
        requireProjectMaterialsAcknowledged(id, data, "定版");
        if (!Objects.equals(sourceRevision, sourceFingerprint(id, data, request.full())))
            throw new BusinessException("材料、流程或结构图已变化，请重新加载后确认");
        data.put("confirmedBy", SecurityUtils.getUsername());
        data.put("confirmedAt", LocalDateTime.now().toString());
        data.put("confirmedSource", sourceFingerprint(id, data, request.full()));
        beginEdit(parse(oldRaw), data);
        mapper.write(id, data.toString());
        return response(id, mapper.read(id), request);
    }

    /** 显式制定后仅负责人可编辑；定版后需通过升级进入下一次制定。 */
    /** 图片库维护：engineering:drawing:edit 可在未定版草稿上改附件，不要求是制定负责人。 */
    private void requireImageWrite(ObjectNode data, ProductWorkSpecDraftDTO input) {
        if (!Boolean.TRUE.equals(input.getImageMaintenance())) {
            requireOwner(data);
            return;
        }
        if (data.hasNonNull("finalizedVersionId")) throw new BusinessException("作业规范已定版，请先升级新版本");
        // 任务码 dev-20261204-021：工程图片维护不再要求已有制定负责人，只要求工程图片权限。
        if (!cn.dev33.satoken.stp.StpUtil.hasPermission("engineering:drawing:edit"))
            throw new BusinessException("无工程图片维护权限");
    }

    private void requireOwner(ObjectNode data) {
        if (data.hasNonNull("finalizedVersionId")) throw new BusinessException("作业规范已定版，请先升级新版本");
        if (!data.hasNonNull("preparedById") || data.path("preparedById").asLong() == 0)
            throw new BusinessException("请先点击制定规范");
        if (Objects.equals(data.path("preparedById").asLong(), SecurityUtils.getUserId())) return;
        throw new BusinessException(readOnlyMessage(data));
    }

    /** 管理员 / 工程主管（engineering:all）可改派负责人；换人后原负责人立即只读。 */
    public boolean canAssignOwner() {
        try {
            return SecurityUtils.hasRole("engineering:all") || SecurityUtils.hasRole("admin")
                || SecurityUtils.hasPermission("*:*:*") || SecurityUtils.hasPermission("*");
        } catch (Exception e) {
            return false;
        }
    }

    private String ownerLabel(ObjectNode data) {
        String name = data.path("preparedByName").asText("");
        return name.isBlank() ? "未指定" : name;
    }

    private String readOnlyMessage(ObjectNode data) {
        return "当前作业规范由 " + ownerLabel(data) + " 制定，你只能查看；如需修改请联系负责人或由工程主管改派";
    }

    private Map<String, Object> lock(Long id) {
        Map<String, Object> row = mapper.lock(id);
        if (row == null) throw new BusinessException("产品不存在");
        // 草稿/待审核以版本行正文为准（dev-20261210-003）。
        if (draftRows != null) {
            String active = mapper.readDraft(id);
            if (active != null) {
                Map<String, Object> merged = new java.util.HashMap<>(row);
                merged.put("work_spec_json", active);
                return merged;
            }
        }
        return row;
    }
    private String raw(Map<String, Object> row) {
        Object value = row.get("work_spec_json");
        if (value instanceof byte[] bytes) return new String(bytes, StandardCharsets.UTF_8);
        return value == null ? null : value.toString();
    }
    private void checkRevision(String revision, String raw) {
        if (!Objects.equals(revision, digest(raw == null ? "" : raw)))
            throw new BusinessException("工程规范已被其他入口修改，请重新加载后编辑");
    }
    /** 新模型写 DRAFT 行正文（mediumtext 原样保存）后无需再读整份 JSON；旧模型仍回读数据库列。 */
    private String afterWrite(Long id, String json) {
        return draftRows != null ? json : mapper.read(id);
    }
    private ProductFullVO requireProduct(Long id) {
        Map<Long, ProductFullVO> cache = PRODUCT_CACHE.get();
        if (cache != null) {
            ProductFullVO cached = cache.get(id);
            if (cached != null) return cached;
        }
        if (mapper.exists(id) == 0) throw new BusinessException("产品不存在");
        ProductFullVO product = products.getFullProductDetail(id);
        if (product == null || product.getProduct() == null) throw new BusinessException("产品不存在");
        if (cache != null) cache.put(id, product);
        return product;
    }

    /** 一次 get/save/response 内复用产品聚合与草稿引用清单，避免 inspect、sourceData、刀模标签重复查库。 */
    private final class RequestData {
        private final Long id;
        private ProductFullVO full;
        private boolean fullLoaded;
        private Map<Long, Map<String, Object>> draftFiles;
        private RequestData(Long id) { this.id = id; }
        private ProductFullVO full() {
            if (!fullLoaded) {
                full = requireProduct(id);
                fullLoaded = true;
            }
            return full;
        }
        private void draftFiles(Map<Long, Map<String, Object>> files) { this.draftFiles = files; }
        private Map<Long, Map<String, Object>> draftFiles() {
            if (draftFiles == null) draftFiles = draftFilesById(id);
            return draftFiles;
        }
    }
    private Map<Long, Map<String, Object>> draftFilesById(Long id) {
        Map<Long, Map<String, Object>> available = new java.util.HashMap<>();
        for (var file : mapper.draftFiles(id)) {
            Long attachmentId = ((Number) file.get("attachmentId")).longValue();
            // 与 workSpecRef 一致：重复的历史来源取最早的有效引用。
            available.merge(attachmentId, file, (a, b) ->
                ((Number) a.get("refId")).longValue() <= ((Number) b.get("refId")).longValue() ? a : b);
        }
        return available;
    }

    private void syncDraftAttachmentNames(ObjectNode spec, Map<Long, Map<String, Object>> available) {
        for (JsonNode entry : spec.path("draftAttachments")) {
            var file = available.get(entry.path("attachmentId").asLong());
            if (file != null && file.get("displayName") instanceof String name && !name.isBlank())
                ((ObjectNode) entry).put("displayName", name);
        }
    }

    private ObjectNode response(Long id, String raw) {
        return response(id, raw, new RequestData(id));
    }

    private ObjectNode response(Long id, String raw, RequestData request) {
        ObjectNode data = parse(raw);
        if (data.path("draftAttachments").isArray()) {
            Map<Long, Map<String, Object>> available = request.draftFiles();
            // 展示名属于当前引用；清单中的旧缓存不能覆盖后端生成结果。
            syncDraftAttachmentNames(data, available);
            var files = data.putArray("draftFiles");
            for (JsonNode entry : data.path("draftAttachments")) {
                ObjectNode file = available.containsKey(entry.path("attachmentId").asLong()) ? json.valueToTree(available.get(entry.path("attachmentId").asLong())) : json.createObjectNode();
                file.setAll((ObjectNode) entry); files.add(file);
            }
        } else data.set("draftFiles", json.valueToTree(mapper.draftFiles(id)));
        data.set("projectMaterialsCheck", inspectProjectMaterials(id, data.get("projectMaterials"), request.full()));
        data.put("revision", digest(raw == null ? "" : raw));
        ObjectNode sources = sourceData(id, data, request.full());
        String sourceRevision = digest(sources.toString());
        data.put("sourceRevision", sourceRevision);
        boolean approved = data.hasNonNull("confirmedSource")
                && data.path("confirmedSource").asText().equals(sourceRevision);
        data.put("approved", approved);
        data.remove("confirmedSource");
        ObjectNode publicSources = sources.deepCopy();
        publicSources.remove(java.util.List.of("structure", "structureMissing"));
        data.set("sourceData", publicSources);
        if (inkKit != null) {
            var check=inkKit.checkRouting(publicSources.path("routing"));
            var warnings=data.putArray("inkWarnings");
            if (!check.verified()) warnings.add(check.message());
            else if (!check.gaps().isEmpty()) warnings.add("以下色号暂无可用油墨："+check.gaps().stream().map(item->String.valueOf(item.get("resourceCode"))).collect(java.util.stream.Collectors.joining("、"))+"；规范可继续保存和发布，生产开工前须补齐");
        }
        if (!approved) data.remove(java.util.List.of("confirmedBy", "confirmedAt"));
        return data;
    }
    private ObjectNode parse(String raw) {
        try {
            if (raw == null || raw.isBlank()) return json.createObjectNode();
            JsonNode node = json.readTree(raw);
            if (!(node instanceof ObjectNode object)) throw new BusinessException("工程规范数据格式错误");
            if (object.hasNonNull("projectMaterials")) object.set("projectMaterials", normalizeProjectMaterials(object.get("projectMaterials")));
            return object;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new BusinessException("工程规范数据解析失败，请联系管理员");
        }
    }
    private void validate(Long id, ProductWorkSpecDTO dto) {
        JsonNode dieLocation = dto.getDieLocation();
        if (dieLocation != null && !dieLocation.isNull()) {
            if (dieLocation.isTextual()) {
                if (dieLocation.textValue().length() > 500)
                    throw new BusinessException("刀模位置旧版文本不能超过500字");
            } else if (dieLocation.isObject()) {
                if (dieLocation.size() > 1000)
                    throw new BusinessException("刀模位置记录不能超过1000条");
                var fields = dieLocation.fields();
                while (fields.hasNext()) {
                    var entry = fields.next();
                    if (entry.getKey().isBlank() || entry.getKey().length() > 200
                            || !entry.getValue().isTextual() || entry.getValue().textValue().length() > 100)
                        throw new BusinessException("刀模位置记录格式错误或内容超过长度限制");
                }
            } else {
                throw new BusinessException("刀模位置只能是旧版文本或按材料行填写的对象");
            }
        }
        if (dto.getEmboss() != null) dto.getEmboss().forEach((key, value) -> {
            if (!EMBOSS_KEYS.contains(key)) throw new BusinessException("未知凹凸参数");
        });
        color(dto.getRequirementsColor());
        if (dto.getChanges() != null) dto.getChanges().forEach(change -> {
            if (change == null) throw new BusinessException("变更记录格式错误");
            color(change.getColor());
        });
        requireObject(dto.getDieRefs(), 1000, "项目材料默认刀模");
        requireObject(dto.getDieRowRefs(), 1000, "刀模行级指定");
        requireObject(dto.getNotApplicable(), 100, "页签不适用标记");
        if (dto.getStructureFileId() != null) structure(id, dto.getStructureFileId());
    }
    private void color(String value) {
        if (value != null && !value.isBlank() && !COLORS.contains(value)) throw new BusinessException("不支持的文字颜色");
    }
    private void requireObject(JsonNode value, int maxEntries, String label) {
        if (value == null || value.isNull()) return;
        if (!value.isObject()) throw new BusinessException(label + "必须按 key 记录为对象");
        if (value.size() > maxEntries) throw new BusinessException(label + "最多 " + maxEntries + " 条");
    }
    private SysAttachment structure(Long id, Long fileId) {
        SysAttachment file = attachments.selectById(fileId);
        List<SysAttachmentRef> refs = attachmentRefs.selectList(new QueryWrapper<SysAttachmentRef>()
                .eq("attachment_id", fileId).in("source_type", "product", "work_spec").eq("source_id", id)
                .eq("deleted", false));
        if (file == null || refs.isEmpty() || (!"结构图".equals(file.getCategory())
                && refs.stream().noneMatch(ref -> "ENG_STR".equals(ref.getDocumentType()))))
            throw new BusinessException("请选择该产品已有的结构图");
        String name = file.getFileName() == null ? "" : file.getFileName().toLowerCase(java.util.Locale.ROOT);
        String mime = file.getFileType() == null ? "" : file.getFileType();
        if (!mime.startsWith("image/") && !mime.contains("pdf") && !name.matches(".*\\.(png|jpg|jpeg|webp|gif|bmp|svg|pdf)$"))
            throw new BusinessException("结构图请选择可预览的图片或PDF打印件");
        return file;
    }
    private String sourceFingerprint(Long id, ObjectNode data, ProductFullVO full) {
        return digest(sourceData(id, data, full).toString());
    }
    /** 页面与确认指纹使用同一份引用数据；仅返回纸张需要的产品字段，避免带出价格。 */
    private ObjectNode sourceData(Long id, ObjectNode data, ProductFullVO full) {
        ObjectNode sources = json.createObjectNode();
        ObjectNode product = json.createObjectNode();
        product.put("productId", full.getProduct().getProductId());
        product.put("productCode", full.getProduct().getProductCode());
        product.put("productName", full.getProduct().getProductName());
        product.put("customerName", full.getProduct().getCustomerName());
        sources.set("product", product);
        sources.set("bom", json.valueToTree(full.getBom()));
        if (materialSchemes != null) sources.set("materialSchemes", materialSchemes.resolve(full.getBom()));
        sources.set("routing", json.valueToTree(full.getRouting()));
        if (data.has("projectMaterials")) sources.set("projectMaterials", data.get("projectMaterials"));
        if (data.hasNonNull("structureFileId")) {
            SysAttachment file = attachments.selectById(data.path("structureFileId").asLong());
            if (file == null) sources.put("structureMissing", true);
            else sources.set("structure", json.valueToTree(file));
        }
        return sources;
    }
    private String digest(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
