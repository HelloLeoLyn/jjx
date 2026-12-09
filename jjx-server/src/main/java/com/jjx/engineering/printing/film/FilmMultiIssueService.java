package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 出片申请（dev-20261208-165 多产品多行；dev-20261209-013 恢复三段式）：一次提交落
 * biz_request(PRINT_FILM) 申请单与逐张片身份，状态「待出片」；每行按自己的
 * film_style_current 生效版本冻结。单产品且当前发布版本行全选时直接用档案设计图，
 * 其余情况必须上传本次底片图。出片与回片是后续两个登记动作，不在这里完成。
 */
@Service
@RequiredArgsConstructor
public class FilmMultiIssueService {
    static final String MODEL = "MULTI_ISSUE";
    static final String BIZ_COPY = "film_copy";
    static final int MAX_PRODUCTS = 20;
    static final int MAX_STYLES = 100;

    private final FilmVersionRepository versions;
    private final FilmVersionQuery versionQuery;
    private final FilmVersionSnapshot snapshots;
    private final StyleDeletionRepository styleLocks;
    private final FilmRequestRepository requests;
    private final FilmCopyLifecycleRepository copies;
    private final MaintenanceAuditRepository audit;
    private final RedisSequenceService numbers;
    private final ISysAttachmentService attachments;

    /** 出片申请：只登记申请与片身份（待出片），不生成可用底片。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> apply(FilmCommands.MultiIssue input, MultipartFile design) {
        check(input != null && input.products() != null
                && !input.products().isEmpty() && input.products().size() <= MAX_PRODUCTS,
                "请选择1至" + MAX_PRODUCTS + "个产品");
        BigDecimal quantity = input.quantity();
        check(quantity != null && quantity.signum() > 0
                        && quantity.compareTo(BigDecimal.valueOf(5000)) <= 0
                        && quantity.stripTrailingZeros().scale() <= 0,
                "出片数量必须为1至5000的整数张");
        check(input.unit() == null || "张".equals(input.unit().trim()), "按张管理的菲林片单位只能是张");
        String remark = optional(input.remark(), 500, "说明");
        String operation = required(input.operationId(), 64, "请求编号");
        String user = user();

        Map<Long, List<Long>> selected = new TreeMap<>();
        Set<Long> allStyles = new TreeSet<>();
        for (FilmCommands.MultiIssueProduct product : input.products()) {
            check(product != null && product.productId() != null && product.productId() > 0, "产品ID无效");
            List<Long> styleIds = product.styleIds();
            check(styleIds != null && !styleIds.isEmpty() && styleIds.size() <= MAX_STYLES,
                    "每个产品请选择1至" + MAX_STYLES + "个色版行");
            for (Long styleId : styleIds) {
                check(styleId != null && styleId > 0, "色版行ID无效");
                check(allStyles.add(styleId), "同一色版行不能重复选择");
            }
            check(selected.put(product.productId(), new ArrayList<>(new TreeSet<>(styleIds))) == null,
                    "产品不能重复选择");
        }
        if (allStyles.size() > MAX_STYLES) throw new BusinessException(422, "一次最多出片 " + MAX_STYLES + " 个色版行");

        String hash = hash(input, quantity, remark);
        Map<String, Object> previous = replay(operation, hash);
        if (previous != null) return previous;

        // 锁序与草稿发布一致：产品主档升序 → 色版行升序，避免与停用/发布成环。
        Map<Long, FilmVersionModels.Master> masters = new LinkedHashMap<>();
        for (Long productId : selected.keySet()) {
            FilmVersionModels.Master master = versions.master(productId, true);
            check(master != null, "产品尚未建立菲林主档：" + productId);
            masters.put(productId, master);
        }
        Map<Long, String> statuses = styleLocks.lockStatuses(allStyles);
        previous = replay(operation, hash);
        if (previous != null) return previous;

        Map<Long, FilmVersionModels.Version> currents = new LinkedHashMap<>();
        Map<Long, Map<Long, Long>> pointers = new LinkedHashMap<>();
        for (Map.Entry<Long, FilmVersionModels.Master> entry : masters.entrySet()) {
            FilmVersionModels.Version current = versions.current(entry.getValue().masterId());
            check(current != null, "产品还没有已发布菲林版本：" + entry.getKey());
            currents.put(entry.getKey(), current);
            pointers.put(entry.getKey(), versions.stylePointers(entry.getValue().masterId()));
        }

        Map<Long, JsonNode> rows = new LinkedHashMap<>();
        Map<Long, FilmVersionModels.Version> usedVersions = new LinkedHashMap<>();
        for (Map.Entry<Long, List<Long>> entry : selected.entrySet()) {
            long productId = entry.getKey();
            for (Long styleId : entry.getValue()) {
                String status = statuses.get(styleId);
                check(FilmEngineeringQuery.STYLE_ACTIVE.equals(status),
                        "色版行不可出片：" + styleId + "（" + statusLabel(status) + "）");
                long versionId = pointers.get(productId).getOrDefault(styleId, currents.get(productId).versionId());
                FilmVersionModels.Version version = versions.version(versionId);
                check(version != null && version.masterId() == masters.get(productId).masterId(),
                        "色版行生效版本不存在：" + styleId);
                usedVersions.putIfAbsent(versionId, version);
                JsonNode row = snapshots.stylesById(snapshots.parse(version.contentSnapshot())).get(styleId);
                check(row != null, "色版行不在其生效版本中，请刷新后重试：" + styleId);
                check(row.path("productId").asLong() == productId, "色版行不属于当前产品：" + styleId);
                ObjectNode frozen = row.deepCopy();
                frozen.put("filmVersionId", versionId);
                frozen.put("versionNo", version.versionNo());
                rows.put(styleId, frozen);
            }
        }

        boolean single = selected.size() == 1;
        long productId = selected.keySet().iterator().next();
        FilmVersionModels.Version current = currents.get(productId);
        ObjectNode currentContent = snapshots.parse(current.contentSnapshot());
        long archiveFilmId = currentContent.path("sourceFilm").path("filmId").asLong(0);
        boolean fullSelect = single
                && snapshots.stylesById(currentContent).keySet().equals(new LinkedHashSet<>(selected.get(productId)));

        Long archiveDesignId = null;
        if (fullSelect) {
            check(archiveFilmId > 0, "当前发布版本没有来源档案，不能直接使用档案设计图");
            Map<String, Object> film = versionQuery.film(archiveFilmId);
            check(film != null, "菲林档案不存在");
            Object designFile = film.get("designFileId");
            check(designFile instanceof Number file && file.longValue() > 0,
                    "档案没有设计图，请上传本次出片的底片图");
            archiveDesignId = ((Number) designFile).longValue();
        } else {
            check(design != null && !design.isEmpty(), "请上传本次出片的底片图");
        }

        Long filmIdOut = single ? archiveFilmId : null;
        Long sharedVersionId = usedVersions.size() == 1 ? usedVersions.keySet().iterator().next() : null;
        // 出片申请单：多产品片没有单一档案，biz_id 记 0，来源仍由逐行快照表达。
        String requestNo = numbers.generateBusinessNumberByType("PRINT_REQUEST", "BR-", "yyMM'-'", 4);
        long requestId = requests.create(filmIdOut == null ? 0L : filmIdOut, requestNo, quantity,
                input.dueDate(), remark, user);
        List<Long> copyIds = new ArrayList<>();
        Long designFileId = archiveDesignId;
        Map<String, Object> designSource = fullSelect
                ? archiveSource(archiveFilmId, archiveDesignId, current)
                : null;
        String designSourceJson = designSource == null ? null : MaintenanceAuditRepository.json(designSource);
        List<Map<String, Object>> productVersions = productVersions(selected, rows);
        Map<String, Object> snapshot = snapshot(designSource, filmIdOut, productId, single, productVersions, rows);
        int count = quantity.intValueExact();
        for (int index = 0; index < count; index += 1) {
            long copyId = copies.createIssueCopy(
                    numbers.generateBusinessNumberByType("PRINT_COPY", "FC-", "yyMM'-'", 4),
                    filmIdOut, requestId, designFileId,
                    fullSelect ? designSourceJson : null,
                    fullSelect ? snapshot : null,
                    FilmLifecycleEnums.CopyStatus.REQUESTED,
                    single && sharedVersionId != null ? sharedVersionId : null, user);
            copyIds.add(copyId);
        }
        if (!fullSelect) {
            long uploaded = attachments.uploadAttachment(design, BIZ_COPY, copyIds.getFirst(), null);
            designFileId = uploaded;
            designSource = uploadSource(uploaded, design, productVersions);
            designSourceJson = MaintenanceAuditRepository.json(designSource);
            snapshot = snapshot(designSource, filmIdOut, productId, single, productVersions, rows);
            for (Long copyId : copyIds)
                copies.bindIssueDesign(copyId, uploaded, designSourceJson, snapshot, user);
        }
        for (Long copyId : copyIds) {
            copies.cover(copyId, allStyles, user);
            Map<String, Object> after = new LinkedHashMap<>();
            after.put("copyId", copyId);
            after.put("status", FilmLifecycleEnums.CopyStatus.REQUESTED.name());
            after.put("styleCount", allStyles.size());
            after.put("designSource", designSource);
            audit.lifecycleEvent(copyId, FilmLifecycleEnums.Action.REQUEST.name(), Map.of(), after,
                    "提交出片申请（" + allStyles.size() + " 行）", user, operation);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("requestId", requestId);
        result.put("requestNo", requestNo);
        result.put("copyIds", copyIds);
        result.put("quantity", copyIds.size());
        result.put("status", FilmLifecycleEnums.CopyStatus.REQUESTED.name());
        result.put("styleCount", allStyles.size());
        result.put("productCount", selected.size());
        result.put("designFileId", designFileId);
        result.put("designSource", designSource);
        audit.lifecycleReceipt("FILM_REQUEST", requestId, "REQUEST", user, operation, hash, result);
        return result;
    }

    private Map<String, Object> archiveSource(long filmId, long designFileId, FilmVersionModels.Version version) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("source", "ARCHIVE");
        source.put("filmId", filmId);
        source.put("designFileId", designFileId);
        source.put("versionId", version.versionId());
        source.put("versionNo", version.versionNo());
        return source;
    }

    private Map<String, Object> uploadSource(long designFileId, MultipartFile design,
                                             List<Map<String, Object>> productVersions) {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("source", "UPLOAD");
        source.put("designFileId", designFileId);
        source.put("fileName", design.getOriginalFilename());
        source.put("versions", productVersions);
        return source;
    }

    /** 每个产品实际用到的版本号；上传图来源和追溯页都靠它区分。 */
    private List<Map<String, Object>> productVersions(Map<Long, List<Long>> selected, Map<Long, JsonNode> rows) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<Long, List<Long>> entry : selected.entrySet()) {
            Map<Long, Integer> versionsOfProduct = new LinkedHashMap<>();
            for (Long styleId : entry.getValue()) {
                JsonNode row = rows.get(styleId);
                versionsOfProduct.putIfAbsent(row.path("filmVersionId").asLong(), row.path("versionNo").asInt());
            }
            List<Map<String, Object>> versions = new ArrayList<>();
            for (Map.Entry<Long, Integer> version : versionsOfProduct.entrySet()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("versionId", version.getKey());
                item.put("versionNo", version.getValue());
                versions.add(item);
            }
            Map<String, Object> product = new LinkedHashMap<>();
            product.put("productId", entry.getKey());
            product.put("versions", versions);
            result.add(product);
        }
        return result;
    }

    private Map<String, Object> snapshot(Map<String, Object> designSource, Long filmId, long productId,
                                         boolean single, List<Map<String, Object>> productVersions,
                                         Map<Long, JsonNode> rows) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("model", MODEL);
        snapshot.put("schemaVersion", 1);
        snapshot.put("origin", MODEL);
        snapshot.put("designSource", designSource);
        snapshot.put("filmId", filmId);
        snapshot.put("productId", single ? productId : null);
        snapshot.put("products", productVersions);
        List<JsonNode> styles = new ArrayList<>(rows.values());
        styles.sort(Comparator.comparingLong(row -> row.path("styleId").asLong()));
        snapshot.put("styles", styles);
        return snapshot;
    }

    private String hash(FilmCommands.MultiIssue input, BigDecimal quantity, String remark) {
        List<Object> products = new ArrayList<>();
        for (FilmCommands.MultiIssueProduct product : input.products()) {
            products.add(Map.of("productId", product.productId(),
                    "styleIds", new TreeSet<>(product.styleIds())));
        }
        return DisableImpactSupport.sha256(MaintenanceAuditRepository.json(Arrays.asList(
                products, quantity, input.dueDate() == null ? null : input.dueDate().toString(),
                remark == null ? null : remark)));
    }

    private Map<String, Object> replay(String operation, String hash) {
        MaintenanceAuditRepository.Receipt receipt = audit.receipt(operation);
        if (receipt == null) return null;
        if (!hash.equals(receipt.hash())) throw new BusinessException(409, "同一请求编号的内容不同");
        return receipt.result();
    }

    private static String statusLabel(String status) {
        return switch (Objects.toString(status, "")) {
            case FilmEngineeringQuery.STYLE_DRAFT -> "草稿";
            case FilmEngineeringQuery.STYLE_DISABLED -> "已停用";
            case FilmEngineeringQuery.STYLE_VOID -> "已作废";
            default -> "关联失效";
        };
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }

    private static String required(String value, int max, String label) {
        String text = optional(value, max, label);
        check(text != null, "缺少" + label);
        return text;
    }

    private static String optional(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多" + max + "字");
        return text.isEmpty() ? null : text;
    }

    private static String user() {
        String name = SecurityUtils.getUsername();
        if (name == null || name.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return name;
    }
}
