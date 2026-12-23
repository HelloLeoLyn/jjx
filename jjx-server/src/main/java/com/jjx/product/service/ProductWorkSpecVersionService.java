package com.jjx.product.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.system.domain.entity.SysAttachmentRef;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.enums.YesNoEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.domain.vo.ProductVo;
import com.jjx.product.enums.ColorCheckItemEnum;
import com.jjx.product.enums.WorkSpecResourceType;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 产品作业规范发布版本服务（dev-20261011-008）
 * 发布 = 把当前工作态资料固化为不可变版本：规范正文存快照，BOM/路线/图纸记引用（+哈希）。
 */
@Service
@RequiredArgsConstructor
public class ProductWorkSpecVersionService {
    /** 作业规范版本状态；新工单/新订单绑定只允许 PUBLISHED，历史读取按持久化 ID 不变。 */
    private static final String STATUS_PUBLISHED = "PUBLISHED";
    private static final String STATUS_RETIRED = "RETIRED";
    /** 两步审核（任务码 dev-20261205-014）：待审核 / 已驳回。 */
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_REJECTED = "REJECTED";

    /** 列表筛选的制定状态（任务码 dev-20261205-013）：与前端 WorkSpecDraftState 取值一致。 */
    private static final String FILTER_UNPREPARED = "UNPREPARED";
    private static final String FILTER_PREPARING = "PREPARING";
    private static final String FILTER_FINALIZED = "FINALIZED";
    private static final String FILTER_PENDING_REVIEW = "PENDING_REVIEW";
    private static final String FILTER_BASIS_CHANGED = "BASIS_CHANGED";
    private static final Set<String> FILTER_STATUSES = Set.of(
            FILTER_UNPREPARED, FILTER_PREPARING, FILTER_FINALIZED, FILTER_PENDING_REVIEW,
            FILTER_BASIS_CHANGED);

    /** 制定状态派生值：工作态 JSON 的负责人/定版标记，列表筛选与展示共用同一口径。 */
    private record DraftState(Long preparedById, String preparedByName, Long finalizedVersionId,
                              Long pendingVersionId, String pendingVersionNo) {}

    @org.springframework.beans.factory.annotation.Autowired private ProductWorkSpecService draftService;

    private final ProductWorkSpecMapper workSpecMapper;
    private final ProductMapper productMapper;
    private final SysAttachmentMapper attachmentMapper;
    private final ProductWorkSpecVersionMapper versionMapper;
    private final ProductWorkSpecItemMapper itemMapper;
    private final WorkSpecDocsetSnapshotService docsetSnapshotService;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.engineering.image.EngineeringImageService engineeringImages;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WorkSpecDraftRowService draftRows;
    /** 附件引用（dev-20261019-017）：图集条目补二级资料类型 documentType。 */
    private final SysAttachmentRefMapper attachmentRefMapper;
    private final ObjectMapper json;
    /** 路线明细读取：印刷行菲林样式的「当前在用」基准（任务码 dev-20261205-012）。 */
    private final EngineeringRoutingItemMapper routingItemMapper;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jjx.engineering.printing.ink.InkBatchQuery inkBatches;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jjx.system.service.ProductCustomerDocumentService customerDocuments;

    /** 002：规范发布事务提交后复评工程任务；测试/无 Spring 环境可为空。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jjx.engineering.workitem.EngineeringWorkItemPublishHook workItemPublishHook;

    /** 020：定版发布前核对已回签确认图，防止静默换图；测试/无 Spring 环境可为空。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jjx.sales.confirmation.SignedConfirmationPublishGuard confirmationPublishGuard;

    /** 定版后按冻结印刷项复查路线待晒版（任务码 dev-20261203-020）。 */
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.engineering.printing.film.RoutePlateDemandService routeDemand;

    /** 上传根目录（补算历史附件 sha256 用；dev-20261011-034）。 */
    @Value("${file.upload.path:./upload}")
    private String uploadBasePath;

    /** 凹凸差异字段：内部键 → 中文名（dev-20261011-023）。 */
    private static final Object[][] EMBOSS_DIFF_FIELDS = {
            {"setupHeight", "调机高度"}, {"requiredHeight", "要求高度"},
            {"upperTemperature", "上模温度"}, {"lowerTemperature", "下模温度"},
            {"pressTime", "下压时间"}, {"holdTime", "保持时间"},
    };

    /** 工程图种（与前端 productFileCategories.ENGINEERING_DRAWING_CATEGORIES 对齐；dev-20261011-034）。 */
    private static final List<String> DRAWING_CATEGORIES = List.of(
            "结构图", "外形尺寸图", "面板图", "线路图", "组装图", "包装图",
            "印刷指导图", "确认图", "菲林", "模具", "刀模参数图", "其他工程图", "产品图集");

    /** 样品资料类别（dev-20261011-034）。 */
    private static final List<String> SAMPLE_FILE_CATEGORIES = List.of("样品照片", "客户确认样品");

    /** 发布时「未纳入」的子页签（固定提示；dev-20261011-034：工程图集/样品资料已纳入，去掉「样品」）。 */
    private static final List<String> NOT_INCLUDED = List.of(
            "客供资料", "领料单", "油墨", "实际检测记录");

    /** 兼容入口：一步定版（仅内部与历史测试使用；HTTP 入口已改为 submit + approve）。 */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion publish(Long productId, String changeSummary) {
        return publish(productId, changeSummary, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion publish(Long productId, String changeSummary, String revision) {
        try (var scope = draftService == null ? null : draftService.beginProductCache()) {
            return createVersion(productId, changeSummary, revision, STATUS_PUBLISHED);
        }
    }

    /** 提交定版（任务码 dev-20261205-014）：负责人提交后生成待审核版本，审核通过才生效。 */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion submit(Long productId, String changeSummary, String revision) {
        if (changeSummary == null || changeSummary.isBlank())
            throw new BusinessException("请填写修订说明");
        if (pendingVersion(productId) != null)
            throw new BusinessException("已有待审核的定版，请等待审核或由审核人驳回");
        try (var scope = draftService == null ? null : draftService.beginProductCache()) {
            return createVersion(productId, changeSummary, revision, STATUS_PENDING);
        }
    }

    private ProductWorkSpecVersion createVersion(Long productId, String changeSummary, String revision, String status) {
        if (workSpecMapper.lock(productId) == null) {
            throw new BusinessException("产品不存在: " + productId);
        }
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("产品不存在: " + productId);
        }
        String raw = workSpecMapper.read(productId);
        if (raw == null || raw.isBlank()) {
            raw = "{}";
        }
        ObjectNode draft = (ObjectNode) parseSafe(raw);
        boolean managed = draft.path("draftManaged").asBoolean();
        if (!draft.hasNonNull("preparedById") || draft.path("preparedById").asLong() == 0)
            throw new BusinessException("请先点击制定规范");
        if (!java.util.Objects.equals(draft.path("preparedById").asLong(), SecurityUtils.getUserId()))
            throw new BusinessException("只有当前制定负责人可以定版；如需他人定版，请先转交负责人");
        if (managed) {
            if (draft.hasNonNull("finalizedVersionId") && (sha256(raw).equals(revision) || draft.path("finalizedFromRevision").asText().equals(revision))) {
                ProductWorkSpecVersion previous = versionMapper.selectById(draft.path("finalizedVersionId").asLong());
                if (previous == null || !productId.equals(previous.getProductId())) throw new BusinessException("原定版版本不存在");
                return previous;
            }
            if (!sha256(raw).equals(revision)) throw new BusinessException("草稿已变化，请重新加载后定版");
            if (!draft.hasNonNull("preparedById") || draft.path("preparedByName").asText().isBlank()) throw new BusinessException("请先保存编制负责人");
            // 定版只归当前制定负责人；他人需先由负责人/工程主管改派（dev-20261020-013）。
            if (!java.util.Objects.equals(draft.path("preparedById").asLong(), SecurityUtils.getUserId()))
                throw new BusinessException("只有当前制定负责人可以定版；如需他人定版，请先转交负责人");
        }

        if (draft.hasNonNull("projectMaterials")) draftService.requireProjectMaterialsAcknowledged(productId, draft, "定版");
        requireCustomerDocsSelected(productId, draft);

        // 提交定版的前置（任务码 dev-20261205-014）：无现行 BOM / 工艺路线硬拦；发行信息必填。
        if (STATUS_PENDING.equals(status)) {
            requireEngineeringImages(productId);
            if (product.getCurrentBomId() == null)
                throw new BusinessException("该产品没有现行 BOM，不能提交定版；请先在 BOM 管理设为现行");
            if (product.getCurrentRouteId() == null)
                throw new BusinessException("该产品没有现行工艺路线，不能提交定版；请先在工艺路线设为现行");
            if (draft.path("issueUnit").asText("").isBlank())
                throw new BusinessException("请填写发行单位");
            if (draft.path("issueDate").asText("").isBlank())
                throw new BusinessException("请填写发行日期");
        }

        Long draftRowId = draftRows == null ? null : draftRows.draftRowId(productId);
        String versionNo;
        if (draftRowId != null) {
            ProductWorkSpecVersion draftRow = versionMapper.selectById(draftRowId);
            if (draftRow == null || draftRow.getVersionNo() == null)
                throw new BusinessException("草稿版本行不存在，请刷新后重试");
            versionNo = draftRow.getVersionNo();
        } else {
            int seq = Math.toIntExact(versionMapper.selectCount(
                    Wrappers.<ProductWorkSpecVersion>lambdaQuery()
                            .eq(ProductWorkSpecVersion::getProductId, productId))) + 1;
            versionNo = "V" + seq + ".0";
        }

        List<ProductWorkSpecItem> items = new ArrayList<>();
        // 新定版仅冻结色号需求；不修改原草稿或历史发布版本。
        ObjectNode specContent = draft.deepCopy();
        specContent.remove("inkBatches");
        String specSnapshot = specContent.toString();
        items.add(newItem(WorkSpecResourceType.SPEC_JSON.getCode(), null, null, null, specSnapshot, sha256(specSnapshot), 0));
        // BOM：引用当前已批准版本（记来源 + 版本号）
        if (product.getCurrentBomId() != null) {
            ObjectNode ref = json.createObjectNode();
            ref.put("bomId", product.getCurrentBomId());
            if (product.getCurrentBomVersion() != null) ref.put("bomVersion", product.getCurrentBomVersion());
            items.add(newItem(WorkSpecResourceType.BOM.getCode(), product.getCurrentBomId(), null, null,
                    ref.toString(), null, 1));
        }
        // 工艺路线：引用当前已批准版本
        if (product.getCurrentRouteId() != null) {
            ObjectNode ref = json.createObjectNode();
            ref.put("routingId", product.getCurrentRouteId());
            if (product.getCurrentRoutingVersion() != null) ref.put("routingVersion", product.getCurrentRoutingVersion());
            items.add(newItem(WorkSpecResourceType.ROUTING.getCode(), product.getCurrentRouteId(), null, null,
                    ref.toString(), null, 2));
        }
        // 结构图 + 工程图集 + 样品资料：逐条引用附件（记 attachmentId + 类别/图种 + 版本 + sha256）
        // dev-20261011-034：由「单张结构图」扩为「多张 DRAWING 条目」，去重后按 id 升序。
        int drawingOrder = 3;
        Set<Long> usedDrawingIds = new HashSet<>();
        Long structureFileId = structureFileId(raw);
        if (!managed && structureFileId != null) {
            SysAttachment structure = attachmentMapper.selectById(structureFileId);
            if (structure != null && usedDrawingIds.add(structure.getId())) {
                items.add(drawingItem(structure, "结构图", drawingOrder++));
            }
        }
        for (SysAttachment att : managed ? List.<SysAttachment>of() : drawingAttachments(productId)) {
            if (usedDrawingIds.add(att.getId())) {
                items.add(drawingItem(att, att.getCategory(), drawingOrder++));
            }
        }
        for (SysAttachment att : managed ? List.<SysAttachment>of() : attachmentsByCategory(productId, SAMPLE_FILE_CATEGORIES)) {
            if (usedDrawingIds.add(att.getId())) {
                items.add(drawingItem(att, att.getCategory(), drawingOrder++));
            }
        }

        // 完整文档快照（dev-20261013-010）：在写库前构建并校验；缺件 / 解析失败 / 哈希不符 / 源并发变化即失败。
        LocalDateTime publishedAt = LocalDateTime.now();
        WorkSpecDocsetSnapshotService.DocsetSnapshot snapshot =
                withoutInkBatches(docsetSnapshotService.build(product, versionNo, displayName(), publishedAt, changeSummary));
        // 定版即进入开工前准备：路线仍有未晒版样式时提醒工程/网版，版放行后自动关闭（dev-20261203-020）。
        if (routeDemand != null) routeDemand.notifySnapshot(snapshot.json());

        int fileOrder = drawingOrder;
        for (WorkSpecDocsetSnapshotService.SnapshotFile file : snapshot.files()) {
            ObjectNode ref = json.createObjectNode();
            ref.put("attachmentId", file.attachmentId());
            if (file.section() != null) ref.put("section", file.section());
            if (file.category() != null) ref.put("category", file.category());
            if (file.documentType() != null && !file.documentType().isBlank()) ref.put("documentType", file.documentType());
            if (file.fileName() != null) ref.put("fileName", file.fileName());
            if (file.sha256() != null) ref.put("sha256", file.sha256());
            items.add(newItem(WorkSpecResourceType.DOCSET_FILE.getCode(), file.attachmentId(), null,
                    file.section(), ref.toString(), file.sha256(), fileOrder++));
        }
        items.add(newItem(WorkSpecResourceType.DOCSET_JSON.getCode(), null, null, null,
                snapshot.json(), snapshot.manifestHash(), fileOrder));

        String manifest = items.stream()
                .sorted(Comparator.comparing(ProductWorkSpecItem::getResourceType))
                .map(i -> i.getResourceType() + "|" + (i.getSourceId() == null ? "" : i.getSourceId())
                        + "|" + (i.getContentHash() == null ? "" : i.getContentHash()))
                .collect(Collectors.joining("\n"));

        ProductWorkSpecVersion version;
        if (draftRowId != null) {
            // 草稿改为版本行（dev-20261210-003）：提交=冻结同一条行，不再新建行。
            version = versionMapper.selectById(draftRowId);
            version.setOutputType("PRODUCT");
            version.setOutputId(productId);
            version.setChangeSummary(changeSummary);
            version.setManifestHash(sha256(manifest));
            version.setPublishedAt(STATUS_PUBLISHED.equals(status) ? publishedAt : null);
            version.setPublishedBy(displayName());
            if (draft.hasNonNull("basedOnVersionId")) version.setBasedOnVersionId(draft.path("basedOnVersionId").asLong());
            versionMapper.updateById(version);
            itemMapper.delete(Wrappers.<ProductWorkSpecItem>lambdaQuery()
                    .eq(ProductWorkSpecItem::getSpecVersionId, draftRowId));
        } else {
            version = new ProductWorkSpecVersion();
            version.setProductId(productId);
            version.setOutputType("PRODUCT");
            version.setOutputId(productId);
            version.setVersionNo(versionNo);
            version.setStatus(status);
            version.setChangeSummary(changeSummary);
            version.setManifestHash(sha256(manifest));
            version.setPublishedAt(STATUS_PUBLISHED.equals(status) ? publishedAt : null);
            version.setPublishedBy(displayName());
            if (draft.hasNonNull("basedOnVersionId")) version.setBasedOnVersionId(draft.path("basedOnVersionId").asLong());
            version.setDeleted(0);
            versionMapper.insert(version);
        }

        for (ProductWorkSpecItem item : items) {
            item.setSpecVersionId(version.getId());
            itemMapper.insert(item);
        }
        if (managed) {
            ObjectNode next = draft.deepCopy();
            if (STATUS_PENDING.equals(status)) {
                next.put("pendingVersionId", version.getId());
                next.put("pendingVersionNo", versionNo);
                next.put("pendingRevision", revision == null ? "" : revision);
                next.remove("rejectReason");
                next.remove("rejectedVersionNo");
                next.remove("rejectedAt");
                workSpecMapper.write(productId, next.toString());
                draftService.recordOperation(productId, "提交定版 " + versionNo, draft, next);
            } else {
                next.put("finalizedVersionId", version.getId());
                next.put("finalizedFromRevision", revision);
                workSpecMapper.write(productId, next.toString());
                draftService.recordOperation(productId, "定版 " + versionNo, draft, next);
            }
        }
        // 草稿行先保留 DRAFT 让正文写入该行，最后再切提交/发布状态（dev-20261210-003）。
        if (draftRowId != null) {
            version.setStatus(status);
            versionMapper.updateById(version);
        }
        if (confirmationPublishGuard != null) confirmationPublishGuard.requireMatchesSignedImages(version);
        return version;
    }
    @Transactional(readOnly = true)
    public Map<String, Object> precheck(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) throw new BusinessException("产品不存在: " + productId);
        String raw = workSpecMapper.read(productId);
        ObjectNode draft = (ObjectNode) parseSafe(raw == null || raw.isBlank() ? "{}" : raw);
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        ArrayNode checks = json.createArrayNode();

        // 全局：负责人、待审核版本（不属任何页签，页面放在顶部）。
        Long preparedById = draft.path("preparedById").isNumber() ? draft.path("preparedById").asLong() : null;
        if (preparedById == null) addBlocker(checks, blockers, null, "owner", "尚未点击「制定规范」，没有制定负责人");
        else if (!java.util.Objects.equals(preparedById, SecurityUtils.getUserId()))
            addBlocker(checks, blockers, null, "owner", "只有当前制定负责人可以提交定版");
        if (preparedById != null && draft.path("preparedByName").asText("").isBlank())
            addBlocker(checks, blockers, null, "ownerName", "请先保存编制负责人");
        ProductWorkSpecVersion pending = pendingVersion(productId);
        if (pending != null) addBlocker(checks, blockers, null, "pending", "已有待审核版本 " + pending.getVersionNo());

        // 客供资料：有资料 + 至少一个定版打印勾选；测试直接 new 服务时该依赖为空，跳过以免影响既有用例。
        if (customerDocuments != null) {
            Set<Long> customerIds = customerAttachmentIds(productId);
            if (customerIds.isEmpty()) {
                addBlocker(checks, blockers, "customer", "customer.docs", "缺少客供资料");
            } else {
                Set<Long> selected = customerPrintIds(draft);
                if (customerIds.stream().noneMatch(selected::contains))
                    addBlocker(checks, blockers, "customer", "customer.print", "客供资料未勾选定版打印");
            }
        }

        // 未完成订单客户未回签（含从未发送确认书）：预检与发布共用同一判断（dev-20261218-022）。
        if (confirmationPublishGuard != null) {
            for (String message : confirmationPublishGuard.unsignedOrderBlockers(productId))
                addBlocker(checks, blockers, null, "customer.receipt", message);
        }

        // 作业规范：结构图 + BOM/项目材料 + 工艺路线/作业流程 + 发行单位/日期。
        if (!draft.path("structureFileId").isNumber() || draft.path("structureFileId").asLong(0) <= 0)
            addBlocker(checks, blockers, "spec", "spec.structure", "缺结构图");
        if (product.getCurrentBomId() == null) {
            addBlocker(checks, blockers, "spec", "spec.bom", "该产品没有现行 BOM");
        } else if (projectMaterialRows(draft.path("projectMaterials")) > 0) {
            // 有现行 BOM 即视为有料（BOM 无明细属异常数据，不单独处理）；项目材料为空按 BOM 回退打印，不再阻断（dev-20261211-020）。
            try {
                draftService.requireProjectMaterialsAcknowledged(productId, draft, "定版");
            } catch (BusinessException e) {
                addBlocker(checks, blockers, "spec", "spec.materialsAck", e.getMessage());
            }
        }
        if (product.getCurrentRouteId() == null) {
            addBlocker(checks, blockers, "spec", "spec.routing", "该产品没有现行工艺路线");
        } else {
            Long routingItems = routingItemMapper.selectCount(Wrappers.<EngineeringRoutingItem>lambdaQuery()
                    .eq(EngineeringRoutingItem::getRoutingId, product.getCurrentRouteId()));
            if (routingItems == null || routingItems == 0)
                addBlocker(checks, blockers, "spec", "spec.routingItems", "作业流程为空");
        }
        if (draft.path("issueUnit").asText("").isBlank())
            addBlocker(checks, blockers, "spec", "spec.issueUnit", "请填写发行单位");
        if (draft.path("issueDate").asText("").isBlank())
            addBlocker(checks, blockers, "spec", "spec.issueDate", "请填写发行日期");
        int missingDieRows = draftService == null ? 0 : draftService.missingDieRows(productId, draft);
        if (missingDieRows > 0)
            addWarning(checks, warnings, "spec", "spec.materialDie",
                    "项目材料有 " + missingDieRows + " 行未关联刀模，可继续提交定版");

        // 工程图片：必需图阻断，建议图只提示（dev-20261211-016：不再单独校验客供资料图）。
        Map<String, List<String>> imageCheck = engineeringImageCheck(productId);
        for (String name : imageCheck.get("blockers")) addBlocker(checks, blockers, "atlas", "atlas.required", name);
        for (String message : imageCheck.get("warnings")) addWarning(checks, warnings, "atlas", "atlas.optional", message);

        // 油墨调配记录表（dev-20261211-037）：无印刷工序=灰；有印刷工序未调墨=黄；有记录=绿；不阻断。
        boolean hasPrintProcess = false;
        if (product.getCurrentRouteId() != null) {
            Long printItems = routingItemMapper.selectCount(Wrappers.<EngineeringRoutingItem>lambdaQuery()
                    .eq(EngineeringRoutingItem::getRoutingId, product.getCurrentRouteId())
                    .eq(EngineeringRoutingItem::getMajorCategory, "PRINT"));
            hasPrintProcess = printItems != null && printItems > 0;
        }
        long inkCount = 0;
        if (inkBatches != null) {
            try {
                Object total = inkBatches.list(null, null, false, productId, 1, 1).get("total");
                inkCount = total instanceof Number number ? number.longValue() : 0;
            } catch (RuntimeException ignored) {
                inkCount = 0;
            }
        }
        if (!hasPrintProcess) addNa(checks, "ink", "ink.na", "无印刷工序，不涉及调墨");
        else if (inkCount == 0) addWarning(checks, warnings, "ink", "ink.missing", "尚未调墨，定版前可补充");
        else addOk(checks, "ink", "ink.ok", "已调墨");

        // 分色检查表（dev-20261211-037）：未开始=灰、部分=黄、全部=绿；“错误”只黄提示，不阻断。
        JsonNode colorItems = draft.path("colorCheck").path("items");
        int colorTotal = ColorCheckItemEnum.codes().size();
        int colorChecked = 0;
        int colorIncorrect = 0;
        for (var names = colorItems.fieldNames(); names.hasNext(); ) {
            String result = colorItems.path(names.next()).path("result").asText("");
            if (result.isBlank()) continue;
            colorChecked++;
            if ("INCORRECT".equals(result)) colorIncorrect++;
        }
        if (colorChecked == 0) addNa(checks, "color", "color.na", "分色检查表未开始（0/" + colorTotal + "）");
        else if (colorChecked < colorTotal)
            addWarning(checks, warnings, "color", "color.partial", "分色检查已查 " + colorChecked + "/" + colorTotal);
        else addOk(checks, "color", "color.ok", "分色检查已完成");
        if (colorIncorrect > 0)
            addWarning(checks, warnings, "color", "color.incorrect", "分色检查有 " + colorIncorrect + " 项错误，请确认");

        List<Map<String, Object>> basis = new ArrayList<>();
        basis.add(basisValue("BOM", versionText(product.getCurrentBomId(), product.getCurrentBomVersion(), "无现行 BOM")));
        basis.add(basisValue("工艺路线", versionText(product.getCurrentRouteId(), product.getCurrentRoutingVersion(), "无现行工艺路线")));
        basis.add(basisValue("图纸", draft.path("draftAttachments").size() + " 张"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checks", checks);
        result.put("blockers", blockers);
        result.put("warnings", warnings);
        result.put("basis", basis);
        return result;
    }

    /**
     * 已发布版本的就绪判定（任务码 dev-20261210-026）：只读该版本快照，不看当前草稿、负责人与待审核态。
     * 返回结构与提交前检查一致（checks/blockers/warnings），供页签圆点在版本视图复用。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> versionReadiness(Long versionId) {
        String snapshotJson = workSpecMapper.versionSnapshot(versionId);
        if (snapshotJson == null || snapshotJson.isBlank())
            throw new BusinessException("该版本缺少完整快照，不能判定就绪");
        JsonNode snapshot = parseSafe(snapshotJson);
        JsonNode spec = snapshot.path("spec");
        ArrayNode checks = json.createArrayNode();
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        long customerFiles = 0;
        boolean customerPrinted = false;
        List<String> imageTypes = new ArrayList<>();
        for (JsonNode file : snapshot.path("files")) {
            if ("customer".equals(file.path("section").asText(""))) {
                customerFiles++;
                if (file.path("printSelected").asBoolean(false)) customerPrinted = true;
            }
            String type = file.path("documentType").asText("");
            if (type.isBlank()) continue;
            String mime = file.path("mime").asText("");
            if (mime.startsWith("image/") || isSnapshotImageName(file.path("fileName").asText("")))
                imageTypes.add(type);
        }
        Set<String> routeCategories = new LinkedHashSet<>();
        for (JsonNode item : snapshot.path("routing").path("items")) {
            String category = item.path("processCategory").asText("");
            if (!category.isBlank()) routeCategories.add(category);
        }
        boolean hasDies = imageTypes.contains("ENG_DIE");
        boolean hasStyles = imageTypes.contains("ENG_PLATE");

        if (customerFiles == 0) addBlocker(checks, blockers, "customer", "customer.docs", "缺少客供资料");
        else if (!customerPrinted) addBlocker(checks, blockers, "customer", "customer.print", "客供资料未勾选定版打印");

        if (spec.path("structureFileId").asLong(0) <= 0)
            addBlocker(checks, blockers, "spec", "spec.structure", "缺结构图");
        if (snapshot.path("bom").path("items").isEmpty())
            addBlocker(checks, blockers, "spec", "spec.bom", "该版本没有 BOM");
        // 有 BOM 即视为有料：项目材料为空按 BOM 回退打印，不再阻断（dev-20261211-020）。
        if (snapshot.path("routing").path("items").isEmpty())
            addBlocker(checks, blockers, "spec", "spec.routingItems", "作业流程为空");
        if (spec.path("issueUnit").asText("").isBlank())
            addBlocker(checks, blockers, "spec", "spec.issueUnit", "请填写发行单位");
        if (spec.path("issueDate").asText("").isBlank())
            addBlocker(checks, blockers, "spec", "spec.issueDate", "请填写发行日期");

        if (engineeringImages != null) {
            for (String message : engineeringImages.missingRequiredForSnapshot(
                    imageTypes, routeCategories, hasDies, hasStyles))
                addBlocker(checks, blockers, "atlas", "atlas.required", message);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checks", checks);
        result.put("blockers", blockers);
        result.put("warnings", warnings);
        return result;
    }

    private static boolean isSnapshotImageName(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.matches(".*\\.(png|jpg|jpeg|webp|gif|bmp|svg)$");
    }

    private void addBlocker(ArrayNode checks, List<String> blockers, String tab, String key, String message) {
        ObjectNode node = checks.addObject();
        node.put("key", key);
        if (tab != null) node.put("tab", tab);
        node.put("severity", "blocker");
        node.put("message", message);
        blockers.add(message);
    }

    private void addWarning(ArrayNode checks, List<String> warnings, String tab, String key, String message) {
        ObjectNode node = checks.addObject();
        node.put("key", key);
        if (tab != null) node.put("tab", tab);
        node.put("severity", "warning");
        node.put("message", message);
        warnings.add(message);
    }

    /** 不适用/未开始：页签圆点灰色，不参与阻断与警告列表（dev-20261211-037）。 */
    private void addNa(ArrayNode checks, String tab, String key, String message) {
        ObjectNode node = checks.addObject();
        node.put("key", key);
        if (tab != null) node.put("tab", tab);
        node.put("severity", "na");
        node.put("message", message);
    }

    /** 已完成：页签圆点绿色，不参与阻断与警告列表（dev-20261211-037）。 */
    private void addOk(ArrayNode checks, String tab, String key, String message) {
        ObjectNode node = checks.addObject();
        node.put("key", key);
        if (tab != null) node.put("tab", tab);
        node.put("severity", "ok");
        node.put("message", message);
    }

    private Set<Long> customerAttachmentIds(Long productId) {
        Set<Long> ids = new HashSet<>();
        if (customerDocuments == null) return ids;
        for (Map<String, Object> row : customerDocuments.list(productId)) {
            Object value = row.get("id");
            if (value instanceof Number number) ids.add(number.longValue());
        }
        return ids;
    }

    private Set<Long> customerPrintIds(JsonNode draft) {
        Set<Long> ids = new HashSet<>();
        for (JsonNode id : draft.path("customerPrintAttachmentIds"))
            if (id.isNumber()) ids.add(id.asLong());
        return ids;
    }

    /** 定版/审核发布前按当前草稿复核客供资料及定版打印勾选（dev-20261218-022）。 */
    private void requireCustomerDocsSelected(Long productId, JsonNode draft) {
        if (customerDocuments == null) return;
        Set<Long> customerIds = customerAttachmentIds(productId);
        if (customerIds.isEmpty()) throw new BusinessException("缺少客供资料");
        Set<Long> selected = customerPrintIds(draft);
        if (customerIds.stream().noneMatch(selected::contains))
            throw new BusinessException("客供资料未勾选定版打印");
    }

    private int projectMaterialRows(JsonNode groups) {
        if (groups == null || !groups.isArray()) return 0;
        int count = 0;
        for (JsonNode group : groups)
            count += group.path("materials").isArray() ? group.path("materials").size() : 1;
        return count;
    }

    private Map<String, List<String>> engineeringImageCheck(Long productId) {
        // 轻量口径（dev-20261212-005）：只算类型规则，不拼图片列表；文案保持原样。
        List<String> blockers = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (Map<String, Object> check : engineeringImages.atlasChecks(productId)) {
            String message = Objects.toString(check.get("message"), "");
            if ("blocker".equals(check.get("severity"))) blockers.add("缺少必需工程图片：" + message);
            else warnings.add("尚无" + message + "，可继续提交定版");
        }
        return Map.of("blockers", blockers, "warnings", warnings);
    }

    private void requireEngineeringImages(Long productId) {
        List<String> blockers = engineeringImageCheck(productId).get("blockers");
        if (!blockers.isEmpty()) throw new BusinessException(String.join("；", blockers));
    }

    private Map<String, Object> basisValue(String label, String value) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("value", value);
        return row;
    }

    /** 待审核版本（同一产品最多一条）。 */
    private ProductWorkSpecVersion pendingVersion(Long productId) {
        List<ProductWorkSpecVersion> rows = versionMapper.selectList(Wrappers.<ProductWorkSpecVersion>lambdaQuery()
                .eq(ProductWorkSpecVersion::getProductId, productId)
                .eq(ProductWorkSpecVersion::getStatus, STATUS_PENDING)
                .last("LIMIT 1"));
        return rows == null || rows.isEmpty() ? null : rows.get(0);
    }

    /** 审核通过（PENDING → PUBLISHED）：记录审核人/时间并冻结草稿。 */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion approve(Long versionId) {
        requireReviewer();
        ProductWorkSpecVersion version = versionMapper.selectById(versionId);
        if (version == null) throw new BusinessException("版本不存在: " + versionId);
        if (!STATUS_PENDING.equals(version.getStatus()))
            throw new BusinessException("该版本不是待审核状态，不能审核通过");
        Long productId = version.getProductId();
        if (workSpecMapper.lock(productId) == null) throw new BusinessException("产品不存在: " + productId);
        String raw = workSpecMapper.read(productId);
        ObjectNode draft = (ObjectNode) parseSafe(raw == null || raw.isBlank() ? "{}" : raw);
        if (!draft.hasNonNull("pendingVersionId") || draft.path("pendingVersionId").asLong() != versionId)
            throw new BusinessException("待审核版本与当前草稿不一致，请驳回后重新提交");
        List<ProductWorkSpecItem> items = itemMapper.selectByVersionId(versionId);
        if (!compareSnapshots(parseSafe(specSnapshot(items)), parseSafe(raw)).isEmpty())
            throw new BusinessException("待审核期间草稿已变化，请驳回后重新提交");
        requireCustomerDocsSelected(productId, draft);
        LocalDateTime now = LocalDateTime.now();
        version.setStatus(STATUS_PUBLISHED);
        version.setPublishedAt(now);
        version.setReviewedBy(displayName());
        version.setReviewedAt(now);
        ObjectNode next = draft.deepCopy();
        next.put("finalizedVersionId", versionId);
        next.put("finalizedFromRevision", draft.path("pendingRevision").asText(""));
        clearPending(next);
        // 行模型下先写正文（此时仍 PENDING），再切 PUBLISHED（dev-20261210-003）。
        workSpecMapper.write(productId, next.toString());
        versionMapper.updateById(version);
        if (confirmationPublishGuard != null) confirmationPublishGuard.requireMatchesSignedImages(version);
        draftService.recordOperation(productId, "审核通过 " + version.getVersionNo(), draft, next);
        if (workItemPublishHook != null) workItemPublishHook.afterPublish(productId, versionId);
        return version;
    }

    /** 审核驳回（PENDING → REJECTED）：理由写版本行与工作态，草稿恢复可编辑。 */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion reject(Long versionId, String reason) {
        requireReviewer();
        if (reason == null || reason.isBlank()) throw new BusinessException("请填写驳回理由");
        ProductWorkSpecVersion version = versionMapper.selectById(versionId);
        if (version == null) throw new BusinessException("版本不存在: " + versionId);
        if (!STATUS_PENDING.equals(version.getStatus()))
            throw new BusinessException("该版本不是待审核状态，不能驳回");
        Long productId = version.getProductId();
        if (workSpecMapper.lock(productId) == null) throw new BusinessException("产品不存在: " + productId);
        String raw = workSpecMapper.read(productId);
        ObjectNode draft = (ObjectNode) parseSafe(raw == null || raw.isBlank() ? "{}" : raw);
        LocalDateTime now = LocalDateTime.now();
        version.setReviewedBy(displayName());
        version.setReviewedAt(now);
        version.setRejectReason(reason);
        ObjectNode next = draft.deepCopy();
        clearPending(next);
        next.put("rejectReason", reason);
        next.put("rejectedVersionNo", version.getVersionNo());
        next.put("rejectedAt", now.toString());
        workSpecMapper.write(productId, next.toString());
        // 行模型：驳回回到同一条 DRAFT 行继续编辑；旧流程仍置 REJECTED。
        version.setStatus(draftRows != null && draftRows.activeRowId(productId) != null ? "DRAFT" : STATUS_REJECTED);
        versionMapper.updateById(version);
        draftService.recordOperation(productId, "驳回 " + version.getVersionNo(), draft, next);
        return version;
    }

    private void clearPending(ObjectNode draft) {
        draft.remove("pendingVersionId");
        draft.remove("pendingVersionNo");
        draft.remove("pendingRevision");
    }

    private void requireReviewer() {
        boolean reviewer = SecurityUtils.hasRole("engineering:review")
                || SecurityUtils.hasRole("product:review")
                || SecurityUtils.hasRole("admin");
        if (!reviewer) throw new BusinessException("只有审核人（engineering:review）可以审核定版");
    }

    /** 某产品的发布版本列表（新→旧） */
    @Transactional(readOnly = true)
    public List<ProductWorkSpecVersion> list(Long productId) {
        return versionMapper.selectByProductId(productId);
    }

    /** 按产出身份查发布版本列表（MATERIAL 没有 product_id，历史空 output 列按 PRODUCT 兼容）。 */
    @Transactional(readOnly = true)
    public List<ProductWorkSpecVersion> listByOutput(String outputType, Long outputId) {
        String type = com.jjx.product.enums.ManufacturingOutputType.normalize(outputType).name();
        if (outputId == null) return List.of();
        return versionMapper.selectList(Wrappers.<ProductWorkSpecVersion>lambdaQuery()
                .apply("COALESCE(output_type,'PRODUCT') = {0}", type)
                .apply("COALESCE(output_id, product_id) = {0}", outputId)
                .eq(ProductWorkSpecVersion::getDeleted, 0)
                .orderByDesc(ProductWorkSpecVersion::getId));
    }

    /** 新工单/新订单绑定作业规范：显式 ID 优先并校验归属；否则取该输出最新已发布版本。 */
    @Transactional(readOnly = true)
    public ProductWorkSpecVersion resolvePublishedVersion(Long explicitVersionId, String outputType, Long outputId) {
        String type = com.jjx.product.enums.ManufacturingOutputType.normalize(outputType).name();
        if (explicitVersionId != null) {
            ProductWorkSpecVersion version = versionMapper.selectById(explicitVersionId);
            if (version == null || version.getDeleted() != null && version.getDeleted() == 1) {
                throw new BusinessException("SNAPSHOT_PARTIAL：作业规范版本不存在（versionId=" + explicitVersionId + "）");
            }
            String versionType = version.getOutputType() == null || version.getOutputType().isBlank()
                    ? "PRODUCT" : version.getOutputType();
            Long versionOutputId = version.getOutputId() != null ? version.getOutputId() : version.getProductId();
            if (!type.equals(versionType) || !java.util.Objects.equals(outputId, versionOutputId)) {
                throw new BusinessException("作业规范版本与产出身份不一致（versionId=" + explicitVersionId + "）");
            }
            // 新绑定必须已发布：停用（RETIRED）等非发布版本不得再绑新工单；历史已绑读取走持久化 ID，不经本方法。
            if (!STATUS_PUBLISHED.equals(version.getStatus())) {
                throw new BusinessException("SNAPSHOT_NOT_PUBLISHED：作业规范版本未发布（versionId="
                        + explicitVersionId + "，当前状态 " + version.getStatus() + "）");
            }
            return version;
        }
        ProductWorkSpecVersion latest = versionMapper.selectLatestPublishedByOutput(type, outputId);
        if (latest == null && "MATERIAL".equals(type)) {
            throw new BusinessException("MATERIAL_WORK_SPEC_NOT_PUBLISHED：物料 " + outputId + " 没有已发布作业规范版本");
        }
        return latest;
    }

    /**
     * 停用版本（PUBLISHED → RETIRED；dev-20261011-033）。
     * 停用后不再被「最新已发布版本」选中 → 新工单/新订单不能再绑该版；
     * 已绑定该版的历史工单/订单不受影响（按持久化 versionId 读取）。
     */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion retire(Long versionId) {
        return changeStatus(versionId, STATUS_RETIRED, "该版本已停用");
    }

    /** 恢复版本（RETIRED → PUBLISHED；dev-20261011-033）。 */
    @Transactional(rollbackFor = Exception.class)
    public ProductWorkSpecVersion restore(Long versionId) {
        return changeStatus(versionId, STATUS_PUBLISHED, "该版本已是启用状态");
    }

    /** 仅改 status；不做物理删除（保留版本与历史绑定）。 */
    private ProductWorkSpecVersion changeStatus(Long versionId, String target, String alreadyMessage) {
        ProductWorkSpecVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("发布版本不存在: " + versionId);
        }
        if (target.equals(version.getStatus())) {
            throw new BusinessException(alreadyMessage);
        }
        if (STATUS_PENDING.equals(version.getStatus()) || STATUS_REJECTED.equals(version.getStatus())) {
            throw new BusinessException("待审核或已驳回的版本不能停用或恢复");
        }
        version.setStatus(target);
        version.setUpdateBy(displayName());
        versionMapper.updateById(version);
        if (draftService != null) {
            ObjectNode before = json.createObjectNode().put("versionId", versionId).put("versionNo", version.getVersionNo());
            draftService.recordOperation(version.getProductId(), STATUS_RETIRED.equals(target) ? "停用版本" : "恢复版本", before, before.deepCopy().put("status", target));
        }
        return versionMapper.selectById(versionId);
    }

    /**
     * 发布版本（SPEC_JSON 快照）与当前工作态(work_spec_json)的字段级差异（dev-20261011-023）。
     * 只读预览，不改发布/绑定逻辑。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> diff(Long versionId) {
        ProductWorkSpecVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("发布版本不存在: " + versionId);
        }
        List<ProductWorkSpecItem> items = itemMapper.selectByVersionId(versionId);
        List<Map<String, Object>> fields = buildDiffFields(version, items);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("versionId", version.getId());
        result.put("versionNo", version.getVersionNo());
        result.put("productId", version.getProductId());
        result.put("changed", !fields.isEmpty());
        result.put("fields", fields);
        boolean hasFullSnapshot = items.stream()
                .anyMatch(item -> WorkSpecResourceType.DOCSET_JSON.getCode().equals(item.getResourceType()));
        boolean inkIncluded=parseSafe(specSnapshot(items)).path("inkBatches").isArray();
        // 依据新鲜度（dev-20261205-012）：只与「当前在用」版本比对，不认最新已批准版本。
        result.put("basis", basis(productMapper.selectById(version.getProductId()), items, docsetJson(items)));
        result.put("notIncluded", NOT_INCLUDED.stream()
                .filter(label -> !(hasFullSnapshot && "客供资料".equals(label)))
                .filter(label -> !(inkIncluded && "油墨".equals(label))).toList());
        return result;
    }

    /**
     * 列表用只读状态（任务码 dev-20261215-001）：批量取每个产品的最新已发布版本与已发布版本数；
     * 只有存在 DRAFT/PENDING 版本行时才比较工作态快照，不再逐产品查版本条目、BOM/路线或依据。
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> statuses(List<Long> productIds) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (productIds == null || productIds.isEmpty()) {
            return out;
        }
        List<Long> queryIds = productIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (queryIds.isEmpty()) {
            return out;
        }
        Map<Long, String> workSpecs = readWorkSpecs(queryIds);
        Map<Long, ProductWorkSpecVersion> latestVersions = latestPublishedVersions(queryIds);
        Map<Long, Long> versionCounts = publishedVersionCounts(queryIds);
        Set<Long> draftProductIds = draftProductIds(queryIds);
        Map<Long, String> publishedSnapshots = draftProductIds.isEmpty()
                ? Map.of() : readPublishedSnapshots(List.copyOf(draftProductIds));
        for (Long productId : productIds) {
            if (productId == null) {
                continue;
            }
            ProductWorkSpecVersion latest = latestVersions.get(productId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productId", productId);
            DraftState draft = draftState(workSpecs.get(productId));
            row.put("preparedById", draft.preparedById());
            row.put("preparedByName", draft.preparedByName());
            row.put("finalizedVersionId", draft.finalizedVersionId());
            row.put("pendingVersionId", draft.pendingVersionId());
            row.put("pendingVersionNo", draft.pendingVersionNo());
            row.put("latestVersionId", latest == null ? null : latest.getId());
            row.put("latestVersionNo", latest == null ? null : latest.getVersionNo());
            row.put("latestPublishedAt", latest == null ? null : latest.getPublishedAt());
            row.put("versionCount", versionCounts.getOrDefault(productId, 0L));
            boolean hasUnpublishedChanges = latest != null && draftProductIds.contains(productId)
                    && !compareSnapshots(parseSafe(publishedSnapshots.get(productId)),
                            parseSafe(workSpecs.get(productId))).isEmpty();
            row.put("hasUnpublishedChanges", hasUnpublishedChanges);
            out.add(row);
        }
        return out;
    }

    private Map<Long, ProductWorkSpecVersion> latestPublishedVersions(List<Long> productIds) {
        Map<Long, ProductWorkSpecVersion> out = new HashMap<>();
        for (int i = 0; i < productIds.size(); i += 500) {
            List<Long> chunk = productIds.subList(i, Math.min(i + 500, productIds.size()));
            List<ProductWorkSpecVersion> rows = versionMapper.selectLatestPublishedBatch(chunk);
            if (rows == null) {
                continue;
            }
            for (ProductWorkSpecVersion row : rows) {
                if (row != null && row.getProductId() != null) {
                    out.put(row.getProductId(), row);
                }
            }
        }
        return out;
    }

    private Map<Long, Long> publishedVersionCounts(List<Long> productIds) {
        Map<Long, Long> out = new HashMap<>();
        for (int i = 0; i < productIds.size(); i += 500) {
            List<Long> chunk = productIds.subList(i, Math.min(i + 500, productIds.size()));
            List<Map<String, Object>> rows = versionMapper.countPublishedByProductIds(chunk);
            if (rows == null) {
                continue;
            }
            for (Map<String, Object> row : rows) {
                if (row.get("productId") instanceof Number productId
                        && row.get("versionCount") instanceof Number count) {
                    out.put(productId.longValue(), count.longValue());
                }
            }
        }
        return out;
    }

    private Set<Long> draftProductIds(List<Long> productIds) {
        Set<Long> out = new HashSet<>();
        for (int i = 0; i < productIds.size(); i += 500) {
            List<Long> chunk = productIds.subList(i, Math.min(i + 500, productIds.size()));
            List<Long> rows = workSpecMapper.readBatchDraftProductIds(chunk);
            if (rows == null) {
                continue;
            }
            for (Long row : rows) {
                if (row != null) {
                    out.add(row);
                }
            }
        }
        return out;
    }

    private Map<Long, String> readPublishedSnapshots(List<Long> productIds) {
        Map<Long, String> out = new HashMap<>();
        for (int i = 0; i < productIds.size(); i += 500) {
            List<Long> chunk = productIds.subList(i, Math.min(i + 500, productIds.size()));
            List<Map<String, Object>> rows = workSpecMapper.readBatchPublished(chunk);
            if (rows == null) {
                continue;
            }
            for (Map<String, Object> row : rows) {
                Object id = row.get("productId");
                Object value = row.get("workSpecJson");
                if (id instanceof Number number && value != null) {
                    out.put(number.longValue(), String.valueOf(value));
                }
            }
        }
        return out;
    }

    /**
     * 列表页筛选分页（任务码 dev-20261205-013）：按制定状态、负责人、客户在后端过滤并分页，
     * 返回产品行、总数与负责人候选；不改变 /product/page 的产品分页语义。
     * 制定状态与 statuses 同口径：已定版 = 工作态 finalizedVersionId；依据已变 = 最新已发布版本的
     * 定版依据与产品当前在用版本不一致（复用 basis()，不另写比较口径）。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> filterPage(String status, Long ownerId, Long customerId,
                                          String productCode, String productName, int pageNum, int pageSize) {
        String specStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (specStatus != null && !FILTER_STATUSES.contains(specStatus)) {
            throw new BusinessException("不支持的制定状态筛选：" + status);
        }
        int size = Math.min(Math.max(pageSize, 1), 100);
        int page = Math.max(pageNum, 1);

        List<Map<String, Object>> stateRows = workSpecMapper.candidateStates(customerId, productCode, productName);
        List<Map<String, Object>> owners = new ArrayList<>();
        Set<Long> seenOwners = new HashSet<>();
        if (stateRows != null) {
            for (Map<String, Object> row : stateRows) {
                DraftState state = draftState(row);
                if (state.preparedById() != null && seenOwners.add(state.preparedById())) {
                    Map<String, Object> owner = new LinkedHashMap<>();
                    owner.put("id", state.preparedById());
                    owner.put("name", state.preparedByName() == null || state.preparedByName().isBlank()
                            ? "用户#" + state.preparedById() : state.preparedByName());
                    owners.add(owner);
                }
            }
        }
        List<Long> pageIds;
        int total;
        if (FILTER_BASIS_CHANGED.equals(specStatus)) {
            List<Long> candidates = workSpecMapper.filterPageCandidateIds(customerId, productCode, productName, ownerId);
            List<Long> matched = basisChangedIds(candidates == null ? List.of() : candidates);
            total = matched.size();
            int from = (int) Math.min((long) (page - 1) * size, total);
            int to = Math.min(from + size, total);
            pageIds = new ArrayList<>(matched.subList(from, to));
        } else {
            total = Math.toIntExact(workSpecMapper.countFilterPage(customerId, productCode, productName, ownerId, specStatus));
            pageIds = total == 0 ? List.of() : workSpecMapper.filterPageIds(customerId, productCode, productName, ownerId,
                    specStatus, size, (long) (page - 1) * size);
            if (pageIds == null) pageIds = List.of();
        }
        List<ProductVo> records = productRows(pageIds);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total);
        result.put("owners", owners);
        return result;
    }

    /** 分批读取工作态 JSON，避免单条 IN 过长；返回 productId -> JSON。 */
    private Map<Long, String> readWorkSpecs(List<Long> productIds) {
        Map<Long, String> out = new HashMap<>();
        if (productIds == null || productIds.isEmpty()) {
            return out;
        }
        for (int i = 0; i < productIds.size(); i += 500) {
            List<Long> chunk = productIds.subList(i, Math.min(i + 500, productIds.size()));
            List<Map<String, Object>> rows = workSpecMapper.readBatch(chunk);
            if (rows == null) {
                continue;
            }
            for (Map<String, Object> row : rows) {
                if (row.get("productId") instanceof Number number) {
                    out.put(number.longValue(), (String) row.get("workSpecJson"));
                }
            }
        }
        return out;
    }

    /** SQL 投影的工作态派生字段 → 制定状态；字段缺失/类型不符按未设置处理，与 JSON 口径一致。 */
    private DraftState draftState(Map<String, Object> row) {
        if (row == null) return new DraftState(null, null, null, null, null);
        String preparedByName = row.get("preparedByName") instanceof String text ? text : null;
        String pendingVersionNo = row.get("pendingVersionNo") instanceof String text ? text : null;
        return new DraftState(numberAsLong(row.get("preparedById")), preparedByName,
                numberAsLong(row.get("finalizedVersionId")), numberAsLong(row.get("pendingVersionId")),
                pendingVersionNo);
    }

    private Long numberAsLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    /** 工作态 JSON → 制定状态派生值；读取失败按「未制定/无负责人」处理，由前端提示状态未知。 */
    private DraftState draftState(String raw) {
        Long preparedById = null;
        String preparedByName = null;
        Long finalizedVersionId = null;
        Long pendingVersionId = null;
        String pendingVersionNo = null;
        if (raw != null && !raw.isBlank()) {
            try {
                JsonNode spec = json.readTree(raw);
                if (spec != null) {
                    if (spec.path("preparedById").isNumber()) preparedById = spec.path("preparedById").asLong();
                    if (spec.path("preparedByName").isTextual()) preparedByName = spec.path("preparedByName").asText();
                    if (spec.path("finalizedVersionId").isNumber()) finalizedVersionId = spec.path("finalizedVersionId").asLong();
                    if (spec.path("pendingVersionId").isNumber()) pendingVersionId = spec.path("pendingVersionId").asLong();
                    if (spec.path("pendingVersionNo").isTextual()) pendingVersionNo = spec.path("pendingVersionNo").asText();
                }
            } catch (Exception ignored) {
                // 状态列失败不阻塞版本状态；前端按「状态未知」展示。
            }
        }
        return new DraftState(preparedById, preparedByName, finalizedVersionId, pendingVersionId, pendingVersionNo);
    }

    /** 仅「依据已变」筛选需要比对定版依据；与 statuses 共用 basis()，批量读取版本/条目/产品，不另写口径。 */
    private List<Long> basisChangedIds(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, Product> products = new HashMap<>();
        for (int i = 0; i < ids.size(); i += 500) {
            List<Product> rows = productMapper.selectBatchIds(ids.subList(i, Math.min(i + 500, ids.size())));
            if (rows != null) {
                for (Product product : rows) {
                    if (product != null && product.getProductId() != null) {
                        products.put(product.getProductId(), product);
                    }
                }
            }
        }
        Map<Long, ProductWorkSpecVersion> latestVersions = latestPublishedVersions(ids);
        List<Long> versionIds = latestVersions.values().stream()
                .map(ProductWorkSpecVersion::getId).filter(Objects::nonNull).distinct().toList();
        Map<Long, List<ProductWorkSpecItem>> itemsByVersion = itemsByVersionIds(versionIds);
        List<Long> changed = new ArrayList<>();
        for (Long id : ids) {
            ProductWorkSpecVersion latest = latestVersions.get(id);
            if (latest == null) {
                continue;
            }
            List<ProductWorkSpecItem> items = itemsByVersion.getOrDefault(latest.getId(), List.of());
            if (Boolean.TRUE.equals(basis(products.get(id), items, docsetJson(items)).get("changed"))) {
                changed.add(id);
            }
        }
        return changed;
    }

    private Map<Long, List<ProductWorkSpecItem>> itemsByVersionIds(List<Long> versionIds) {
        Map<Long, List<ProductWorkSpecItem>> out = new HashMap<>();
        if (versionIds == null || versionIds.isEmpty()) {
            return out;
        }
        for (int i = 0; i < versionIds.size(); i += 500) {
            List<ProductWorkSpecItem> rows = itemMapper.selectByVersionIds(
                    versionIds.subList(i, Math.min(i + 500, versionIds.size())));
            if (rows == null) {
                continue;
            }
            for (ProductWorkSpecItem row : rows) {
                if (row != null && row.getSpecVersionId() != null) {
                    out.computeIfAbsent(row.getSpecVersionId(), key -> new ArrayList<>()).add(row);
                }
            }
        }
        return out;
    }

    /** 按筛选后的 ID 顺序回填产品展示行；复用产品读模型，不在本服务重复拼 SQL。 */
    private List<ProductVo> productRows(List<Long> pageIds) {
        if (pageIds.isEmpty()) {
            return List.of();
        }
        Page<Product> page = new Page<>(1, pageIds.size());
        Page<ProductVo> rows = productMapper.getProductFullPage(page,
                Wrappers.<Product>lambdaQuery().in(Product::getProductId, pageIds));
        Map<Long, ProductVo> byId = new HashMap<>();
        if (rows != null && rows.getRecords() != null) {
            for (ProductVo row : rows.getRecords()) {
                if (row != null && row.getProductId() != null) {
                    byId.put(row.getProductId(), row);
                }
            }
        }
        List<ProductVo> ordered = new ArrayList<>();
        for (Long id : pageIds) {
            ProductVo row = byId.get(id);
            if (row != null) {
                ordered.add(row);
            }
        }
        return ordered;
    }

    /**
     * 任意两个已发布版本的字段级差异（dev-20261011-028）：比较两份 SPEC_JSON 快照。
     * 只读展示，不改发布/绑定。
     */
    @Transactional(readOnly = true)
    public Map<String, Object> compare(Long versionIdA, Long versionIdB) {
        ProductWorkSpecVersion a = versionMapper.selectById(versionIdA);
        if (a == null) {
            throw new BusinessException("发布版本不存在: " + versionIdA);
        }
        ProductWorkSpecVersion b = versionMapper.selectById(versionIdB);
        if (b == null) {
            throw new BusinessException("发布版本不存在: " + versionIdB);
        }
        if (!java.util.Objects.equals(a.getProductId(), b.getProductId())) {
            throw new BusinessException("只能比较同一产品的发布版本");
        }
        List<Map<String, Object>> fields = compareSnapshots(
                parseSafe(specSnapshot(a.getId())), parseSafe(specSnapshot(b.getId())));
        addDrawingSetDiff(fields, a, b);
        addDiff(fields, "印刷版本与工艺要求", printingItems(a.getId()), printingItems(b.getId()));
        // 依据对照（dev-20261211-031）：两版定版时引用的 BOM/工艺路线/图纸/菲林样式，并标注各自与现行是否一致。
        List<Map<String, Object>> basis = compareBasis(a, b);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", a.getProductId());
        result.put("changed", !fields.isEmpty());
        result.put("fields", fields);
        result.put("basis", basis);
        result.put("versionA", versionBrief(a));
        result.put("versionB", versionBrief(b));
        boolean inkIncluded=parseSafe(specSnapshot(a.getId())).path("inkBatches").isArray() && parseSafe(specSnapshot(b.getId())).path("inkBatches").isArray();
        result.put("notIncluded", NOT_INCLUDED.stream().filter(label -> !(inkIncluded && "油墨".equals(label))).toList());
        return result;
    }

    /** 追加「工程图 / 样品资料」集合差异（按 图种|附件|哈希 归一比较；dev-20261011-034，支持多条目）。 */
    private void addDrawingSetDiff(List<Map<String, Object>> fields, ProductWorkSpecVersion a, ProductWorkSpecVersion b) {
        String sa = drawingSignature(a.getId());
        String sb = drawingSignature(b.getId());
        if (sa.equals(sb)) {
            return;
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", "工程图 / 样品资料");
        row.put("before", sa);
        row.put("after", sb);
        fields.add(row);
    }

    /** 某版本的 DRAWING 条目签名（资料类型|附件ID|哈希；优先 documentType，旧快照回退 category/operationRef）。 */
    private String drawingSignature(Long versionId) {
        return itemMapper.selectByVersionId(versionId).stream()
                .filter(i -> WorkSpecResourceType.DRAWING.getCode().equals(i.getResourceType()))
                .map(i -> {
                    String key = i.getOperationRef() == null ? "" : i.getOperationRef();
                    JsonNode snapshot = parseSafe(i.getSnapshotJson());
                    if (snapshot.hasNonNull("documentType") && !snapshot.get("documentType").asText().isBlank()) {
                        key = snapshot.get("documentType").asText();
                    }
                    return key + "|"
                            + (i.getSourceId() == null ? "" : i.getSourceId()) + "|"
                            + (i.getContentHash() == null ? "" : i.getContentHash());
                })
                .sorted()
                .collect(Collectors.joining("\n"));
    }

    /** 附件对应的二级资料类型（ref.document_type；多引用取首条非空）。 */
    private String documentTypeOf(Long attachmentId) {
        if (attachmentId == null) return null;
        for (SysAttachmentRef ref : attachmentRefMapper.selectList(Wrappers.<SysAttachmentRef>lambdaQuery()
                .eq(SysAttachmentRef::getAttachmentId, attachmentId)
                .orderByAsc(SysAttachmentRef::getId))) {
            if (ref.getDocumentType() != null && !ref.getDocumentType().isBlank()) return ref.getDocumentType();
        }
        return null;
    }

    private Map<String, Object> versionBrief(ProductWorkSpecVersion version) {
        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("id", version.getId());
        brief.put("versionNo", version.getVersionNo());
        brief.put("publishedAt", version.getPublishedAt());
        brief.put("publishedBy", version.getPublishedBy());
        brief.put("changeSummary", version.getChangeSummary());
        return brief;
    }

    /** 快照 vs 当前工作态的字段级差异（diff 与 statuses 共用）。 */
    private List<Map<String, Object>> buildDiffFields(ProductWorkSpecVersion version, List<ProductWorkSpecItem> items) {
        return compareSnapshots(parseSafe(specSnapshot(items)),
                parseSafe(workSpecMapper.read(version.getProductId())));
    }

    /** 取某发布版本的规范正文快照（SPEC_JSON 项）。 */
    private String specSnapshot(Long versionId) {
        return specSnapshot(itemMapper.selectByVersionId(versionId));
    }

    private String specSnapshot(List<ProductWorkSpecItem> items) {
        for (ProductWorkSpecItem item : items) {
            if (WorkSpecResourceType.SPEC_JSON.getCode().equals(item.getResourceType())) {
                return item.getSnapshotJson();
            }
        }
        return null;
    }

    /** 两份规范正文快照的字段级差异（前一份 vs 后一份）。 */
    private List<Map<String, Object>> compareSnapshots(JsonNode snap, JsonNode cur) {
        List<Map<String, Object>> fields = new ArrayList<>();
        // 仅两份旧快照均包含罐时沿用历史对比；新定版不因草稿残留罐字段误报未发布变更。
        if (snap.has("inkBatches") && cur.has("inkBatches"))
            addDiff(fields, "油墨调配记录", snap.get("inkBatches"), cur.get("inkBatches"));
        addDiff(fields, "项目材料（新增/移除/修改/排序）", normalizedMaterials(snap.get("projectMaterials")),
                normalizedMaterials(cur.get("projectMaterials")));
        addDiff(fields, "工程附件清单", snap.get("draftAttachments"), cur.get("draftAttachments"));
        addDiff(fields, "制定负责人", snap.get("preparedById"), cur.get("preparedById"));
        addDiff(fields, "负责人姓名", snap.get("preparedByName"), cur.get("preparedByName"));
        addDiff(fields, "加工要求", snap.get("engineeringRequirements"), cur.get("engineeringRequirements"));
        addDiff(fields, "刀模位置", snap.get("dieLocation"), cur.get("dieLocation"));
        addDiff(fields, "结构图", snap.get("structureFileId"), cur.get("structureFileId"));
        addDiff(fields, "变更", snap.get("changes"), cur.get("changes"));

        JsonNode se = snap.path("emboss");
        JsonNode ce = cur.path("emboss");
        for (Object[] f : EMBOSS_DIFF_FIELDS) {
            addDiff(fields, "凹凸·" + f[1], se.get((String) f[0]), ce.get((String) f[0]));
        }

        JsonNode spr = snap.path("printRemarks");
        JsonNode cpr = cur.path("printRemarks");
        for (String key : unionKeys(spr, cpr)) {
            addDiff(fields, "印刷整组备注·" + key, spr.get(key), cpr.get(key));
        }

        JsonNode scc = snap.path("colorCheck").path("items");
        JsonNode ccc = cur.path("colorCheck").path("items");
        for (String key : unionKeys(scc, ccc)) {
            addDiff(fields, "分色检查·" + key, scc.path(key).get("result"), ccc.path(key).get("result"));
        }
        return fields;
    }

    /** 比较用项目材料归一（dev-20261211-031）：params 是派生文本，按定版同规则重算后再比，避免伪差异。 */
    private JsonNode normalizedMaterials(JsonNode materials) {
        JsonNode normalized = ProductWorkSpecService.normalizeProjectMaterials(materials);
        if (draftService == null || normalized == null || !normalized.isArray()) return normalized;
        JsonNode copy = normalized.deepCopy();
        for (JsonNode group : copy) {
            JsonNode rows = group.path("materials");
            if (!rows.isArray()) continue;
            for (JsonNode row : rows)
                if (row instanceof ObjectNode object) object.put("params", draftService.projectMaterialParams(row));
        }
        return copy;
    }

    /** 两版定版依据对照（dev-20261211-031）：BOM/工艺路线/图纸/印刷行菲林样式。 */
    private List<Map<String, Object>> compareBasis(ProductWorkSpecVersion a, ProductWorkSpecVersion b) {
        List<ProductWorkSpecItem> itemsA = itemMapper.selectByVersionId(a.getId());
        List<ProductWorkSpecItem> itemsB = itemMapper.selectByVersionId(b.getId());
        JsonNode docsetA = docsetJson(itemsA);
        JsonNode docsetB = docsetJson(itemsB);
        Product product = productMapper.selectById(a.getProductId());
        List<Map<String, Object>> rowsA = basisRows(product, itemsA, docsetA);
        List<Map<String, Object>> rowsB = basisRows(product, itemsB, docsetB);
        String[] fingerprintA = basisFingerprints(itemsA, docsetA);
        String[] fingerprintB = basisFingerprints(itemsB, docsetB);
        List<Map<String, Object>> out = new ArrayList<>();
        int count = Math.min(rowsA.size(), Math.min(rowsB.size(), fingerprintA.length));
        for (int i = 0; i < count; i++) {
            Map<String, Object> rowA = rowsA.get(i);
            Map<String, Object> rowB = rowsB.get(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", rowA.get("label"));
            row.put("a", rowA.get("thisVersion"));
            row.put("b", rowB.get("thisVersion"));
            row.put("changed", !java.util.Objects.equals(fingerprintA[i], fingerprintB[i]));
            row.put("aCurrentChanged", rowA.get("changed"));
            row.put("bCurrentChanged", rowB.get("changed"));
            out.add(row);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> basisRows(Product product, List<ProductWorkSpecItem> items, JsonNode docset) {
        if (product == null) return List.of();
        Object rows = basis(product, items, docset).get("items");
        return rows instanceof List<?> list ? (List<Map<String, Object>>) list : List.of();
    }

    /** 依据指纹：BOM/路线取引用，图纸取附件+哈希，菲林取印刷行+菲林+样式签名。 */
    private String[] basisFingerprints(List<ProductWorkSpecItem> items, JsonNode docset) {
        JsonNode bom = itemJson(items, WorkSpecResourceType.BOM.getCode());
        JsonNode routing = itemJson(items, WorkSpecResourceType.ROUTING.getCode());
        List<String> drawings = new ArrayList<>();
        for (Map<String, Object> file : referencedDrawingFiles(items, docset))
            drawings.add(file.get("attachmentId") + ":" + file.get("sha256"));
        Collections.sort(drawings);
        List<String> films = new ArrayList<>();
        for (Map<String, Object> row : snapshotPrintingRows(docset))
            films.add(row.get("routingItemId") + "|" + row.get("filmId") + "|" + row.get("styleSignature"));
        Collections.sort(films);
        return new String[] {
                bom.path("bomId").asText("") + "|" + bom.path("bomVersion").asText(""),
                routing.path("routingId").asText("") + "|" + routing.path("routingVersion").asText(""),
                String.join(",", drawings),
                String.join(",", films)
        };
    }

    // ==================== 依据新鲜度（任务码 dev-20261205-012） ====================

    /**
     * 定版快照引用的依据 vs 产品「当前在用」版本。
     * 只认 product.current_bom_id/current_bom_version、product.current_route_id/current_routing_version、
     * 图纸类附件（现行标记 + 哈希）与印刷行菲林样式；不读取最新已批准版本，
     * 因此「新版本已出但未设为现行」不提示。
     */
    private Map<String, Object> basis(Product product, List<ProductWorkSpecItem> items, JsonNode docset) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (product != null) {
            rows.add(basisBom(product, items, docset));
            rows.add(basisRouting(product, items, docset));
            rows.add(basisDrawings(product, items, docset));
            rows.add(basisPrinting(product, docset));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("changed", rows.stream().anyMatch(row -> Boolean.TRUE.equals(row.get("changed"))));
        result.put("items", rows);
        return result;
    }

    private Map<String, Object> basisBom(Product product, List<ProductWorkSpecItem> items, JsonNode docset) {
        JsonNode ref = itemJson(items, WorkSpecResourceType.BOM.getCode());
        Long snapshotId = longValue(ref.path("bomId"));
        String snapshotVersion = textOrNull(ref.path("bomVersion"));
        if (snapshotId == null) {
            snapshotId = longValue(docset.path("bom").path("bomId"));
            if (snapshotVersion == null) snapshotVersion = textOrNull(docset.path("product").path("currentBomVersion"));
        }
        Long currentId = product.getCurrentBomId();
        String currentVersion = blankToNull(product.getCurrentBomVersion());
        boolean changed = !java.util.Objects.equals(snapshotId, currentId)
                || (snapshotVersion != null && currentVersion != null && !snapshotVersion.equals(currentVersion));
        return basisRow("BOM", "BOM", snapshotId, snapshotVersion, currentId, currentVersion, changed,
                "本版 BOM " + refText(snapshotId, snapshotVersion) + "；现行 BOM " + refText(currentId, currentVersion));
    }

    private Map<String, Object> basisRouting(Product product, List<ProductWorkSpecItem> items, JsonNode docset) {
        JsonNode ref = itemJson(items, WorkSpecResourceType.ROUTING.getCode());
        Long snapshotId = longValue(ref.path("routingId"));
        String snapshotVersion = textOrNull(ref.path("routingVersion"));
        if (snapshotId == null) {
            snapshotId = longValue(docset.path("routing").path("routingId"));
            if (snapshotVersion == null) snapshotVersion = textOrNull(docset.path("product").path("currentRoutingVersion"));
        }
        Long currentId = product.getCurrentRouteId();
        String currentVersion = blankToNull(product.getCurrentRoutingVersion());
        boolean changed = !java.util.Objects.equals(snapshotId, currentId)
                || (snapshotVersion != null && currentVersion != null && !snapshotVersion.equals(currentVersion));
        return basisRow("ROUTING", "工艺路线", snapshotId, snapshotVersion, currentId, currentVersion, changed,
                "本版路线 " + refText(snapshotId, snapshotVersion) + "；现行路线 " + refText(currentId, currentVersion));
    }

    private Map<String, Object> basisDrawings(Product product, List<ProductWorkSpecItem> items, JsonNode docset) {
        List<Map<String, Object>> referenced = referencedDrawingFiles(items, docset);
        Map<Long, SysAttachment> attachments = referencedAttachments(referenced);
        Map<Long, SysAttachment> library = productDrawingAttachments(product.getProductId());
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        List<String> contentChanged = new ArrayList<>();
        List<String> noLongerCurrent = new ArrayList<>();
        List<String> becameCurrent = new ArrayList<>();
        Set<Long> referencedIds = new HashSet<>();
        for (Map<String, Object> file : referenced) {
            Long attachmentId = file.get("attachmentId") instanceof Number number ? number.longValue() : null;
            if (attachmentId == null) continue;
            referencedIds.add(attachmentId);
            String name = String.valueOf(file.get("name"));
            SysAttachment attachment = attachments.get(attachmentId);
            if (attachment == null) {
                removed.add(name);
                continue;
            }
            String snapshotHash = file.get("sha256") == null ? null : String.valueOf(file.get("sha256"));
            if (snapshotHash != null && attachment.getSha256() != null
                    && !snapshotHash.equalsIgnoreCase(attachment.getSha256())) {
                contentChanged.add(name);
            }
            if (file.get("current") instanceof Boolean snapshotCurrent) {
                boolean current = YesNoEnum.YES.getCode().equals(attachment.getIsCurrent());
                if (snapshotCurrent && !current) noLongerCurrent.add(name);
                if (!snapshotCurrent && current) becameCurrent.add(name);
            }
        }
        for (SysAttachment attachment : library.values()) {
            if (!YesNoEnum.YES.getCode().equals(attachment.getIsCurrent()) || referencedIds.contains(attachment.getId())) continue;
            added.add(attachmentName(attachment));
        }
        Collections.sort(added);
        Collections.sort(removed);
        Collections.sort(contentChanged);
        Collections.sort(noLongerCurrent);
        Collections.sort(becameCurrent);
        List<String> notes = new ArrayList<>();
        if (!added.isEmpty()) notes.add("新增现行 " + added.size() + " 份（" + sampleNames(added) + "）");
        if (!removed.isEmpty()) notes.add("已删除/移出 " + removed.size() + " 份（" + sampleNames(removed) + "）");
        if (!contentChanged.isEmpty()) notes.add("内容变化 " + contentChanged.size() + " 份（" + sampleNames(contentChanged) + "）");
        if (!noLongerCurrent.isEmpty()) notes.add("不再现行 " + noLongerCurrent.size() + " 份（" + sampleNames(noLongerCurrent) + "）");
        if (!becameCurrent.isEmpty()) notes.add("改设现行 " + becameCurrent.size() + " 份（" + sampleNames(becameCurrent) + "）");
        long currentCount = library.values().stream()
                .filter(attachment -> YesNoEnum.YES.getCode().equals(attachment.getIsCurrent())).count();
        boolean changed = !notes.isEmpty();
        return basisRow("DRAWING", "图纸类（结构图/图集/客供/样品）", null, referenced.size() + " 份",
                null, currentCount + " 份", changed, changed ? String.join("；", notes) : "与定版时一致");
    }

    /** 定版时引用的图纸文件：优先新版本冻结的 basis.files（带现行标记），旧版本回退 DOCSET files / DRAWING 条目。 */
    private List<Map<String, Object>> referencedDrawingFiles(List<ProductWorkSpecItem> items, JsonNode docset) {
        List<Map<String, Object>> files = new ArrayList<>();
        JsonNode basisFiles = docset.path("basis").path("files");
        if (basisFiles.isArray() && !basisFiles.isEmpty()) {
            for (JsonNode file : basisFiles) {
                Long attachmentId = longValue(file.path("attachmentId"));
                if (attachmentId == null) continue;
                files.add(drawingFileRef(attachmentId, textOrNull(file.path("displayName")),
                        textOrNull(file.path("fileName")), textOrNull(file.path("category")),
                        textOrNull(file.path("documentType")), textOrNull(file.path("sha256")),
                        file.hasNonNull("current") ? file.path("current").asBoolean() : null));
            }
            return files;
        }
        JsonNode docsetFiles = docset.path("files");
        if (docsetFiles.isArray() && !docsetFiles.isEmpty()) {
            for (JsonNode file : docsetFiles) {
                if ("icon".equals(file.path("section").asText(""))) continue;
                Long attachmentId = longValue(file.path("attachmentId"));
                if (attachmentId == null) continue;
                files.add(drawingFileRef(attachmentId, textOrNull(file.path("displayName")),
                        textOrNull(file.path("fileName")), textOrNull(file.path("category")),
                        textOrNull(file.path("documentType")), textOrNull(file.path("sha256")), null));
            }
            return files;
        }
        for (ProductWorkSpecItem item : items) {
            if (!WorkSpecResourceType.DRAWING.getCode().equals(item.getResourceType())) continue;
            JsonNode ref = parseSafe(item.getSnapshotJson());
            Long attachmentId = item.getSourceId() != null ? item.getSourceId() : longValue(ref.path("attachmentId"));
            if (attachmentId == null) continue;
            files.add(drawingFileRef(attachmentId, null, textOrNull(ref.path("fileName")),
                    item.getOperationRef() != null ? item.getOperationRef() : textOrNull(ref.path("category")),
                    textOrNull(ref.path("documentType")),
                    item.getContentHash() != null ? item.getContentHash() : textOrNull(ref.path("sha256")), null));
        }
        return files;
    }

    private Map<String, Object> drawingFileRef(Long attachmentId, String displayName, String fileName, String category,
                                               String documentType, String sha256, Boolean current) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("attachmentId", attachmentId);
        file.put("name", displayName != null ? displayName : fileName != null ? fileName : "附件#" + attachmentId);
        file.put("category", category);
        file.put("documentType", documentType);
        file.put("sha256", sha256);
        file.put("current", current);
        return file;
    }

    /** 按附件 ID 取定版引用（不限类别/来源，避免草稿附件或客供来源被误判删除；逻辑删除的记录取不到即视为移除）。 */
    private Map<Long, SysAttachment> referencedAttachments(List<Map<String, Object>> referenced) {
        Map<Long, SysAttachment> attachments = new LinkedHashMap<>();
        List<Long> ids = referenced.stream()
                .map(file -> file.get("attachmentId") instanceof Number number ? number.longValue() : null)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return attachments;
        for (SysAttachment attachment : attachmentMapper.selectBatchIds(ids)) {
            attachments.put(attachment.getId(), attachment);
        }
        return attachments;
    }

    /** 产品文件库中的图纸/样品/客供附件（含非现行，用于识别定版引用是否被删除或改设现行）。 */
    private Map<Long, SysAttachment> productDrawingAttachments(Long productId) {
        Map<Long, SysAttachment> attachments = new LinkedHashMap<>();
        if (productId == null) return attachments;
        List<String> categories = new ArrayList<>(DRAWING_CATEGORIES);
        categories.addAll(SAMPLE_FILE_CATEGORIES);
        categories.addAll(WorkSpecDocsetSnapshotService.CUSTOMER_FILE_CATEGORIES);
        for (SysAttachment attachment : attachmentMapper.selectList(Wrappers.<SysAttachment>lambdaQuery()
                .eq(SysAttachment::getBizType, "product")
                .eq(SysAttachment::getBizId, productId)
                .in(SysAttachment::getCategory, categories)
                .orderByAsc(SysAttachment::getId))) {
            attachments.put(attachment.getId(), attachment);
        }
        return attachments;
    }

    private Map<String, Object> basisPrinting(Product product, JsonNode docset) {
        List<Map<String, Object>> snapshotRows = snapshotPrintingRows(docset);
        Map<Long, Map<String, Object>> currentRows = currentPrintingRows(product.getCurrentRouteId());
        List<String> notes = new ArrayList<>();
        Set<Long> matched = new HashSet<>();
        for (Map<String, Object> row : snapshotRows) {
            Long routingItemId = row.get("routingItemId") instanceof Number number ? number.longValue() : null;
            if (routingItemId == null) continue;
            matched.add(routingItemId);
            Map<String, Object> current = currentRows.get(routingItemId);
            if (current == null) {
                notes.add("印刷行 #" + routingItemId + " 已不在现行路线");
                continue;
            }
            boolean filmChanged = !java.util.Objects.equals(row.get("filmId"), current.get("filmId"));
            boolean styleChanged = !String.valueOf(row.get("styleSignature")).equals(String.valueOf(current.get("styleSignature")));
            if (filmChanged) notes.add("印刷行 #" + routingItemId + "：菲林 " + row.get("filmId") + "→" + current.get("filmId"));
            else if (styleChanged) notes.add("印刷行 #" + routingItemId + "：菲林样式变化");
        }
        for (Long routingItemId : currentRows.keySet()) {
            if (!matched.contains(routingItemId)) notes.add("现行路线新增印刷行 #" + routingItemId);
        }
        boolean changed = !notes.isEmpty();
        String detail = changed
                ? String.join("；", notes.subList(0, Math.min(4, notes.size()))) + (notes.size() > 4 ? " 等 " + notes.size() + " 处" : "")
                : "与定版时一致";
        return basisRow("FILM", "印刷行菲林样式", null, snapshotRows.size() + " 行", null, currentRows.size() + " 行", changed, detail);
    }

    private List<Map<String, Object>> snapshotPrintingRows(JsonNode docset) {
        List<Map<String, Object>> rows = new ArrayList<>();
        JsonNode basisPrinting = docset.path("basis").path("printing");
        if (basisPrinting.isArray() && !basisPrinting.isEmpty()) {
            for (JsonNode row : basisPrinting) {
                rows.add(printingRow(longValue(row.path("routingItemId")), longValue(row.path("filmId")),
                        styleSignature(row.path("styles"))));
            }
            return rows;
        }
        JsonNode items = docset.path("printingItems");
        if (items.isArray()) {
            for (JsonNode row : items) {
                JsonNode binding = row.path("filmStyleJson");
                JsonNode styles = binding.isObject() ? binding.path("styles") : row.path("controlledContent").path("styles");
                rows.add(printingRow(longValue(row.path("routingItemId")), longValue(row.path("filmId")), styleSignature(styles)));
            }
        }
        return rows;
    }

    private Map<String, Object> printingRow(Long routingItemId, Long filmId, String styleSignature) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("routingItemId", routingItemId);
        row.put("filmId", filmId);
        row.put("styleSignature", styleSignature);
        return row;
    }

    /** 现行路线的印刷行（major_category=PRINT 且有菲林绑定）；不读取最新路线版本。 */
    private Map<Long, Map<String, Object>> currentPrintingRows(Long routingId) {
        Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
        if (routingId == null || routingItemMapper == null) return rows;
        for (EngineeringRoutingItem item : routingItemMapper.selectList(Wrappers.<EngineeringRoutingItem>lambdaQuery()
                .eq(EngineeringRoutingItem::getRoutingId, routingId)
                .eq(EngineeringRoutingItem::getMajorCategory, "PRINT")
                .isNotNull(EngineeringRoutingItem::getFilmId)
                .orderByAsc(EngineeringRoutingItem::getItemId))) {
            if (item.getItemId() == null) continue;
            rows.put(item.getItemId(), printingRow(item.getItemId(), item.getFilmId(),
                    styleSignature(parseSafe(item.getFilmStyleJson()).path("styles"))));
        }
        return rows;
    }

    /** 菲林样式身份：样式ID|样式编号|色号，排序后比较，不受 JSON 字段顺序影响。 */
    private String styleSignature(JsonNode styles) {
        if (styles == null || !styles.isArray()) return "";
        List<String> parts = new ArrayList<>();
        for (JsonNode style : styles) {
            parts.add(style.path("styleId").asText("") + "|" + style.path("styleNo").asText("")
                    + "|" + style.path("inkColor").asText(""));
        }
        Collections.sort(parts);
        return String.join(",", parts);
    }

    private JsonNode itemJson(List<ProductWorkSpecItem> items, String resourceType) {
        for (ProductWorkSpecItem item : items) {
            if (resourceType.equals(item.getResourceType())) return parseSafe(item.getSnapshotJson());
        }
        return json.missingNode();
    }

    private JsonNode docsetJson(List<ProductWorkSpecItem> items) {
        return itemJson(items, WorkSpecResourceType.DOCSET_JSON.getCode());
    }

    private Map<String, Object> basisRow(String key, String label, Long snapshotRef, String snapshotVersion,
                                         Long currentRef, String currentVersion, boolean changed, String detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("label", label);
        row.put("thisVersion", versionText(snapshotRef, snapshotVersion, "未关联"));
        row.put("currentVersion", versionText(currentRef, currentVersion, "未设置"));
        row.put("thisRef", snapshotRef);
        row.put("currentRef", currentRef);
        row.put("changed", changed);
        row.put("detail", detail);
        return row;
    }

    private String versionText(Long reference, String version, String empty) {
        if (version != null) return version;
        return reference == null ? empty : "#" + reference;
    }

    private String refText(Long reference, String version) {
        if (reference == null && version == null) return "未关联";
        StringBuilder text = new StringBuilder();
        if (reference != null) text.append("#").append(reference);
        if (version != null) {
            if (text.length() > 0) text.append(" ");
            text.append("（").append(version).append("）");
        }
        return text.toString();
    }

    private Long longValue(JsonNode node) {
        return node != null && node.isNumber() && node.asLong() > 0 ? node.asLong() : null;
    }

    private String textOrNull(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? null : blankToNull(node.asText());
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String attachmentName(SysAttachment attachment) {
        if (attachment.getDisplayName() != null && !attachment.getDisplayName().isBlank()) return attachment.getDisplayName();
        if (attachment.getFileName() != null && !attachment.getFileName().isBlank()) return attachment.getFileName();
        return "附件#" + attachment.getId();
    }

    private String sampleNames(List<String> names) {
        return String.join("、", names.subList(0, Math.min(3, names.size()))) + (names.size() > 3 ? " 等" : "");
    }

    /** 发布版本详情（版本 + 条目） */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(Long versionId) {
        ProductWorkSpecVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("发布版本不存在: " + versionId);
        }
        Map<String, Object> result = new HashMap<>();
        result.put("version", version);
        result.put("items", itemMapper.selectByVersionId(versionId));
        result.put("printingItems", printingItems(versionId));
        return result;
    }

    /** 历史及生产读取同一发布快照，缺失时保留未知，绝不读取当前路线替代。 */
    private JsonNode printingItems(Long versionId) {
        for (ProductWorkSpecItem item : itemMapper.selectByVersionId(versionId)) {
            if (WorkSpecResourceType.DOCSET_JSON.getCode().equals(item.getResourceType()))
                return parseSafe(item.getSnapshotJson()).path("printingItems");
        }
        return json.missingNode();
    }

    // ==================== 内部 ====================

    private void addDiff(List<Map<String, Object>> out, String label, JsonNode before, JsonNode after) {
        String b = nodeText(before);
        String a = nodeText(after);
        if (b.equals(a)) {
            return;
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("before", b);
        row.put("after", a);
        out.add(row);
    }

    private String nodeText(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        return node.isValueNode() ? node.asText() : node.toString();
    }

    /** DOCSET_JSON 也包含规范正文；发布前剔除具体罐，并按原算法更新清单哈希。 */
    private WorkSpecDocsetSnapshotService.DocsetSnapshot withoutInkBatches(WorkSpecDocsetSnapshotService.DocsetSnapshot snapshot) {
        try {
            ObjectNode content = (ObjectNode) json.readTree(snapshot.json());
            if (!(content.get("spec") instanceof ObjectNode spec) || !spec.has("inkBatches")) return snapshot;
            spec.remove("inkBatches");
            content.remove("manifestHash");
            String hash = sha256(json.writeValueAsString(content));
            content.put("manifestHash", hash);
            return new WorkSpecDocsetSnapshotService.DocsetSnapshot(json.writeValueAsString(content), hash,
                    snapshot.files(), snapshot.icons(), snapshot.bomItemCount(), snapshot.routingItemCount());
        } catch (Exception error) {
            throw new BusinessException("定版失败：无法生成色号规范快照");
        }
    }

    private JsonNode parseSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return json.createObjectNode();
        }
        try {
            return json.readTree(raw);
        } catch (Exception e) {
            return json.createObjectNode();
        }
    }

    private Set<String> unionKeys(JsonNode a, JsonNode b) {
        Set<String> keys = new TreeSet<>();
        if (a != null && a.isObject()) {
            a.fieldNames().forEachRemaining(keys::add);
        }
        if (b != null && b.isObject()) {
            b.fieldNames().forEachRemaining(keys::add);
        }
        return keys;
    }

    private ProductWorkSpecItem newItem(String type, Long sourceId, Long sourceVersionId, String operationRef,
                                        String snapshotJson, String contentHash, int sortOrder) {
        ProductWorkSpecItem item = new ProductWorkSpecItem();
        item.setResourceType(type);
        item.setSourceId(sourceId);
        item.setSourceVersionId(sourceVersionId);
        item.setOperationRef(operationRef);
        item.setSnapshotJson(snapshotJson);
        item.setContentHash(contentHash);
        item.setSortOrder(sortOrder);
        item.setCreateBy(safeUsername());
        item.setCreateTime(LocalDateTime.now());
        return item;
    }

    /** 从规范正文 JSON 取结结构图附件 ID（可选） */
    private Long structureFileId(String raw) {
        try {
            JsonNode node = json.readTree(raw);
            JsonNode fileId = node.get("structureFileId");
            return fileId != null && fileId.isNumber() ? fileId.asLong() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String sha256(String text) {
        return Sha256Utils.ofText(text);
    }

    /** 工程图集：产品文件库中类别∈工程图种，且现行(is_current)或已下发(released)的图纸附件。 */
    private List<SysAttachment> drawingAttachments(Long productId) {
        return attachmentMapper.selectList(Wrappers.<SysAttachment>lambdaQuery()
                .eq(SysAttachment::getBizType, "product")
                .eq(SysAttachment::getBizId, productId)
                .in(SysAttachment::getCategory, DRAWING_CATEGORIES)
                .and(w -> w.eq(SysAttachment::getIsCurrent, YesNoEnum.YES.getCode())
                        .or().eq(SysAttachment::getReleased, YesNoEnum.YES.getCode()))
                .orderByAsc(SysAttachment::getId));
    }

    /** 产品文件库中指定类别的附件（样品资料等）。 */
    private List<SysAttachment> attachmentsByCategory(Long productId, List<String> categories) {
        return attachmentMapper.selectList(Wrappers.<SysAttachment>lambdaQuery()
                .eq(SysAttachment::getBizType, "product")
                .eq(SysAttachment::getBizId, productId)
                .in(SysAttachment::getCategory, categories)
                .orderByAsc(SysAttachment::getId));
    }

    /** 一条 DRAWING 引用条目：attachmentId + 类别/图种(operationRef) + 版本 + sha256（引用，不复制文件）。 */
    private ProductWorkSpecItem drawingItem(SysAttachment att, String categoryOrRef, int sortOrder) {
        String hash = attachmentSha256(att);
        ObjectNode ref = json.createObjectNode();
        ref.put("attachmentId", att.getId());
        if (att.getFileName() != null) ref.put("fileName", att.getFileName());
        if (att.getCategory() != null) ref.put("category", att.getCategory());
        String documentType = documentTypeOf(att.getId());
        if (documentType != null) ref.put("documentType", documentType);
        if (att.getVersion() != null) ref.put("version", att.getVersion());
        if (att.getFileRole() != null) ref.put("fileRole", att.getFileRole());
        ref.put("sha256", hash);
        return newItem(WorkSpecResourceType.DRAWING.getCode(), att.getId(), null, categoryOrRef,
                ref.toString(), hash, sortOrder);
    }

    /** 附件 sha256：优先取已存值；历史附件为空时按实际文件补算并回写（避免快照哈希悬空）。 */
    private String attachmentSha256(SysAttachment att) {
        if (att.getSha256() != null && !att.getSha256().isBlank()) {
            return att.getSha256();
        }
        if (att.getFilePath() == null || att.getFilePath().isBlank()) {
            return null;
        }
        String hash = Sha256Utils.ofFile(java.nio.file.Path.of(uploadBasePath).resolve(att.getFilePath()));
        if (hash != null) {
            SysAttachment patch = new SysAttachment();
            patch.setId(att.getId());
            patch.setSha256(hash);
            attachmentMapper.updateById(patch);
        }
        return hash;
    }

    private String safeUsername() {
        try {
            return SecurityUtils.getUsername();
        } catch (Exception e) {
            return null;
        }
    }

    private String displayName() {
        try {
            String realName = SecurityUtils.getRealName();
            return (realName != null && !realName.isBlank()) ? realName : SecurityUtils.getUsername();
        } catch (Exception e) {
            return null;
        }
    }
}
