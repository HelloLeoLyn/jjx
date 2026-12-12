package com.jjx.engineering.image;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 工程图片库：按产品汇总菲林图、样式图、刀模设计图、产品作业规范附件。
 * 同一附件只输出一行；类型/排序/打印等业务元数据仍归各来源，不在这里改写。
 */
@Service
@RequiredArgsConstructor
public class EngineeringImageService {
    private static final String TYPE_FILM = "ENG_FLM";
    private static final String TYPE_STYLE = "ENG_PLATE";
    private static final String TYPE_DIE = "ENG_DIE";

    private final EngineeringImageQuery query;
    private final ProductWorkSpecMapper workSpecMapper;
    private final ObjectMapper json;

    public Map<String, Object> list(Long productId, String documentType, String source,
                                    String keyword, Integer pageNum, Integer pageSize) {
        if (productId == null) throw new BusinessException("请选择产品");
        Map<String, Object> product = query.product(productId);
        if (product == null) throw new BusinessException("产品不存在或已删除");

        Map<String, String> typeLabels = new LinkedHashMap<>();
        Set<String> hiddenTypes = new LinkedHashSet<>();
        Set<String> legacyTypes = new LinkedHashSet<>();
        List<Map<String, Object>> typeRules = query.documentTypes();
        for (Map<String, Object> type : typeRules) {
            String key = String.valueOf(type.get("itemKey"));
            typeLabels.put(key, Objects.toString(type.get("label"), ""));
            if (integer(type.get("legacy")) != null && integer(type.get("legacy")) == 1) legacyTypes.add(key);
            // hidden 由字典 ext_data(JSON 字符串 true) 改为表列(TINYINT 1/0)；两种取值都要认。
            Object hiddenFlag = type.get("hidden");
            String hiddenText = Objects.toString(hiddenFlag, "");
            if (Boolean.TRUE.equals(hiddenFlag) || "1".equals(hiddenText) || "true".equalsIgnoreCase(hiddenText))
                hiddenTypes.add(key);
        }
        typeLabels.putIfAbsent(TYPE_STYLE, "菲林样式图");
        typeLabels.putIfAbsent(TYPE_FILM, "菲林");
        typeLabels.putIfAbsent(TYPE_DIE, "刀模设计图");

        Map<Long, Row> chosen = new LinkedHashMap<>();
        Map<Long, Map<String, Object>> dieOriginals = new LinkedHashMap<>();
        // 1) 作业规范/产品引用（优先级最高）
        for (Map<String, Object> ref : query.refs(productId)) {
            Long id = number(ref.get("attachmentId"));
            if (id == null) continue;
            String refSource = String.valueOf(ref.get("refSource"));
            String type = Objects.toString(ref.get("documentType"), "");
            String name = Objects.toString(ref.get("displayName"), "");
            if (name.isBlank()) name = Objects.toString(ref.get("fileName"), "");
            chosen.putIfAbsent(id, new Row(id, name, type, refSource, productCode(product),
                    number(ref.get("fileSize")), integer(ref.get("imageWidth")), integer(ref.get("imageHeight")),
                    Objects.toString(ref.get("fileType"), ""),
                    Objects.toString(ref.get("createdAt"), ""), "work_spec".equals(refSource) ? 0 : 1,
                    number(ref.get("sortOrder"))));
        }
        // 2) 刀模设计图
        List<Map<String, Object>> dies = query.dies(productId, Objects.toString(product.get("machineModel"), ""));
        if (!dies.isEmpty()) {
            List<Long> dieIds = dies.stream().map(d -> number(d.get("dieId"))).filter(Objects::nonNull).toList();
            Map<Long, String> dieNoById = new LinkedHashMap<>();
            for (Map<String, Object> die : dies) dieNoById.put(number(die.get("dieId")), Objects.toString(die.get("dieNo"), ""));
            List<Map<String, Object>> attachments = query.attachmentsByBiz("engineering_die", dieIds);
            dieOriginals.putAll(dieOriginalsByPreview(attachments, chosen.keySet()));
            Set<Long> pairedOriginalIds = new LinkedHashSet<>();
            for (Map<String, Object> original : dieOriginals.values())
                pairedOriginalIds.add(number(original.get("id")));
            for (Map<String, Object> att : attachments) {
                Long id = number(att.get("id"));
                if (id == null || pairedOriginalIds.contains(id)) continue;
                String dieNo = dieNoById.getOrDefault(number(att.get("bizId")), "");
                chosen.putIfAbsent(id, new Row(id, Objects.toString(att.get("fileName"), ""), TYPE_DIE, "die",
                        dieNo, number(att.get("fileSize")), integer(att.get("imageWidth")), integer(att.get("imageHeight")),
                        Objects.toString(att.get("fileType"), ""),
                        Objects.toString(att.get("createdAt"), ""), 2, null));
            }
        }
        // 3) 菲林设计图（经样式关联到产品）
        List<Map<String, Object>> styles = query.styles(productId);
        List<Long> styleIds = styles.stream().map(s -> number(s.get("styleId"))).filter(Objects::nonNull).toList();
        for (Map<String, Object> film : query.films(styleIds)) {
            Long id = number(film.get("fileId"));
            if (id == null) continue;
            Map<String, Object> att = attachmentMeta(List.of(id)).get(id);
            if (att == null) continue;
            chosen.putIfAbsent(id, new Row(id, Objects.toString(att.get("fileName"), ""), TYPE_FILM, "film",
                    Objects.toString(film.get("filmNo"), ""), number(att.get("fileSize")),
                    integer(att.get("imageWidth")), integer(att.get("imageHeight")),
                    Objects.toString(att.get("fileType"), ""), Objects.toString(att.get("createdAt"), ""), 3, null));
        }
        // 4) 样式图
        List<Long> styleFileIds = styles.stream().map(s -> number(s.get("fileId"))).filter(Objects::nonNull).toList();
        Map<Long, Map<String, Object>> styleFiles = attachmentMeta(styleFileIds);
        for (Map<String, Object> style : styles) {
            Long id = number(style.get("fileId"));
            if (id == null) continue;
            Map<String, Object> att = styleFiles.get(id);
            if (att == null) continue;
            chosen.putIfAbsent(id, new Row(id, Objects.toString(att.get("fileName"), ""), TYPE_STYLE, "style",
                    Objects.toString(style.get("styleNo"), ""), number(att.get("fileSize")),
                    integer(att.get("imageWidth")), integer(att.get("imageHeight")),
                    Objects.toString(att.get("fileType"), ""), Objects.toString(att.get("createdAt"), ""), 4, null));
        }

        // 作业规范来源行的打印标记来自草稿附件清单；其它来源不读（VO 上为 null）。
        Map<Long, Boolean> printFlags = draftPrintFlags(productId);
        String typeFilter = trim(documentType);
        String sourceFilter = trim(source);
        String word = trim(keyword).toLowerCase(Locale.ROOT);
        List<String> imageTypes = chosen.values().stream()
                .filter(row -> isImage(row.fileType, row.name))
                .map(Row::type).filter(type -> !type.isBlank()).distinct().toList();
        List<EngineeringImageVO> rows = new ArrayList<>();
        for (Row row : chosen.values()) {
            if (!typeFilter.isEmpty() && !typeFilter.equals(row.type)) continue;
            if (!sourceFilter.isEmpty() && !sourceFilter.equals(row.source)) continue;
            Map<String, Object> original = "die".equals(row.source) ? dieOriginals.get(row.id) : null;
            String originalName = original == null ? null : Objects.toString(original.get("fileName"), "");
            if (!word.isEmpty()) {
                String text = (row.name + " " + row.assocNo + " "
                        + Objects.toString(originalName, "")).toLowerCase(Locale.ROOT);
                if (!text.contains(word)) continue;
            }
            String label = typeLabels.getOrDefault(row.type, row.type.isBlank() ? "未分类" : row.type);
            rows.add(new EngineeringImageVO(row.id, row.name, row.type, label, row.source,
                    sourceLabel(row.source), row.assocNo, row.size, row.width, row.height, row.fileType,
                    isImage(row.fileType, row.name),
                    row.createdAt,
                    "work_spec".equals(row.source) ? printFlags.get(row.id) : null,
                    original == null ? null : number(original.get("id")), originalName));
        }
        rows.sort(Comparator.comparingInt((EngineeringImageVO row) -> priority(row.sourceType()))
                .thenComparing(EngineeringImageVO::assocNo, Comparator.nullsLast(String::compareTo))
                .thenComparing(EngineeringImageVO::name, Comparator.nullsLast(String::compareTo)));

        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        int from = Math.min((page - 1) * size, rows.size());
        int to = Math.min(from + size, rows.size());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", product.get("productId"));
        result.put("productCode", product.get("productCode"));
        result.put("machineModel", product.get("machineModel"));
        result.put("types", typeLabels.entrySet().stream()
                .map(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("value", e.getKey());
                    item.put("label", e.getValue());
                    item.put("hidden", hiddenTypes.contains(e.getKey()));
                    item.put("legacy", legacyTypes.contains(e.getKey()));
                    return item;
                }).toList());
        result.put("imageTypes", imageTypes);
        List<String> missingWarnings = new ArrayList<>();
        result.put("missingRequired",
                missingRequired(typeRules, imageTypes, productId, !dies.isEmpty(), !styles.isEmpty(), missingWarnings));
        result.put("missingOptional", missingWarnings);
        result.put("total", rows.size());
        result.put("pageNum", page);
        result.put("pageSize", size);
        result.put("rows", rows.subList(from, to));
        return result;
    }

    /**
     * 工程图片页签检查项（dev-20261212-005）：只算类型规则，不拼图片列表。
     * 单项保存后前端用返回值局部替换，避免每次都跑全量 precheck。
     */
    public List<Map<String, Object>> atlasChecks(Long productId) {
        Map<String, Object> product = query.product(productId);
        if (product == null) return List.of();
        List<String> warnings = new ArrayList<>();
        List<String> types = imageTypes(productId, product);
        List<String> blockers = missingRequired(query.documentTypes(), types, productId,
                hasDies(productId, product), hasStyles(productId), warnings);
        List<Map<String, Object>> checks = new ArrayList<>();
        for (String name : blockers) checks.add(atlasCheck("atlas.required", "blocker", name));
        for (String name : warnings) checks.add(atlasCheck("atlas.optional", "warning", name));
        return checks;
    }

    private static Map<String, Object> atlasCheck(String key, String severity, String message) {
        Map<String, Object> check = new LinkedHashMap<>();
        check.put("key", key);
        check.put("severity", severity);
        check.put("message", message);
        return check;
    }

    /** 轻量图片类型集合：引用里的图片类型 + 刀模图/菲林/样式图三种来源的存在标记。 */
    private List<String> imageTypes(Long productId, Map<String, Object> product) {
        Set<String> types = new LinkedHashSet<>();
        for (Map<String, Object> ref : query.refs(productId)) {
            String type = Objects.toString(ref.get("documentType"), "");
            if (type.isBlank()) continue;
            if (!isImage(Objects.toString(ref.get("fileType"), ""), Objects.toString(ref.get("fileName"), ""))) continue;
            types.add(type);
        }
        if (hasDies(productId, product)) types.add(TYPE_DIE);
        if (hasStyles(productId)) types.add(TYPE_STYLE);
        if (hasFilms(productId)) types.add(TYPE_FILM);
        return new ArrayList<>(types);
    }

    private boolean hasDies(Long productId, Map<String, Object> product) {
        return !query.dies(productId, Objects.toString(product.get("machineModel"), "")).isEmpty();
    }

    private boolean hasStyles(Long productId) {
        return !query.styles(productId).isEmpty();
    }

    private boolean hasFilms(Long productId) {
        List<Long> styleIds = query.styles(productId).stream()
                .map(style -> number(style.get("styleId"))).filter(Objects::nonNull).toList();
        return !query.films(styleIds).isEmpty();
    }

    /** 定版附件清单使用工程图片页同一汇集规则，完整读取分页结果。 */
    public List<EngineeringImageVO> allImages(Long productId) {
        List<EngineeringImageVO> images = new ArrayList<>();
        for (int page = 1; ; page++) {
            Map<String, Object> result = list(productId, null, null, null, page, 100);
            @SuppressWarnings("unchecked")
            List<EngineeringImageVO> rows = (List<EngineeringImageVO>) result.get("rows");
            images.addAll(rows);
            if (images.size() >= ((Number) result.get("total")).intValue() || rows.isEmpty()) return images;
        }
    }

    /**
     * 新图片规则（dev-20261210-029）：组存在才校验该组；REQUIRED 逐类型判定，
     * GROUP_ANY 组内任一子类型有图即通过；产品级（无组）始终校验。
     */
    /** 版本快照就绪（dev-20261210-026）：用快照里的图片类型与路线组判定，不读当前工作态。 */
    public List<String> missingRequiredForSnapshot(List<String> available, Set<String> routeCategories,
                                                   boolean hasDies, boolean hasStyles) {
        return missingRequired(query.documentTypes(), available, routeCategories, hasDies, hasStyles,
                new ArrayList<>());
    }

    private List<String> missingRequired(List<Map<String, Object>> rules, List<String> available,
                                         long productId, boolean hasDies, boolean hasStyles, List<String> warnings) {
        return missingRequired(rules, available, new LinkedHashSet<>(query.routeCategories(productId)),
                hasDies, hasStyles, warnings);
    }

    private List<String> missingRequired(List<Map<String, Object>> rules, List<String> available,
                                         Set<String> routeCategories, boolean hasDies, boolean hasStyles,
                                         List<String> warnings) {
        Set<String> availableSet = new LinkedHashSet<>(available);
        Set<Integer> exists = new LinkedHashSet<>(Set.of(1, 2, 8, 9));
        for (String category : routeCategories) {
            if ("PANEL".equals(category)) {
                exists.add(10);
                exists.add(11);
            } else if ("UP_LINE".equals(category)) {
                exists.add(14);
                exists.add(15);
            } else if ("DOWN_LINE".equals(category)) {
                exists.add(18);
                exists.add(19);
            }
        }
        if (hasDies) exists.add(3);
        if (hasStyles) exists.add(7);

        List<String> missing = new ArrayList<>();
        Map<Integer, List<String>> groupTypes = new LinkedHashMap<>();
        Map<Integer, List<String>> warnGroupTypes = new LinkedHashMap<>();
        Map<Integer, Map<String, Object>> groupRules = new LinkedHashMap<>();
        for (Map<String, Object> rule : rules) {
            if (integer(rule.get("legacy")) != null && integer(rule.get("legacy")) == 1) continue;
            Integer group = integer(rule.get("groupNo"));
            String code = Objects.toString(rule.get("itemKey"), "");
            String level = Objects.toString(rule.get("requiredLevel"), "OPTIONAL");
            // 客供资料图归“客供资料”页签校验，不在工程图片页提示（dev-20261209-035 口径保留）。
            if ("CUSTOMER".equals(Objects.toString(rule.get("printModule"), ""))) continue;
            if (group != null && group > 0 && !exists.contains(group)) continue;
            if ("GROUP_ANY".equals(level)) {
                groupTypes.computeIfAbsent(group, key -> new ArrayList<>()).add(code);
                groupRules.putIfAbsent(group, rule);
            } else if ("GROUP_ANY_WARN".equals(level)) {
                // 组内任一即可，但缺了只警示不阻断（dev-20261211-020：刀模设计组）。
                warnGroupTypes.computeIfAbsent(group, key -> new ArrayList<>()).add(code);
                groupRules.putIfAbsent(group, rule);
            } else if ("REQUIRED".equals(level) && !availableSet.contains(code)) {
                missing.add(labelOf(rule));
            } else if ("WARNING".equals(level) && !availableSet.contains(code)) {
                // 黄色警示级别（dev-20261211-013）：缺了只提示，不阻断定版。
                warnings.add(labelOf(rule));
            }
        }
        for (Map.Entry<Integer, List<String>> entry : groupTypes.entrySet()) {
            if (entry.getValue().stream().anyMatch(availableSet::contains)) continue;
            missing.add(groupMissingMessage(groupRules.get(entry.getKey())));
        }
        for (Map.Entry<Integer, List<String>> entry : warnGroupTypes.entrySet()) {
            if (entry.getValue().stream().anyMatch(availableSet::contains)) continue;
            warnings.add(groupMissingMessage(groupRules.get(entry.getKey())));
        }
        return missing;
    }

    private static String groupMissingMessage(Map<String, Object> rule) {
        String category = Objects.toString(rule.get("categoryName"), "");
        return category.isBlank() ? "同组图片至少一张" : category + "组内图片至少一张";
    }

    private static String labelOf(Map<String, Object> rule) {
        String category = Objects.toString(rule.get("categoryName"), "");
        String subType = Objects.toString(rule.get("subTypeName"), "");
        if (!category.isBlank() && !subType.isBlank()) return category + "·" + subType;
        return Objects.toString(rule.get("label"), Objects.toString(rule.get("itemKey"), ""));
    }

    /** 作业规范草稿附件清单：attachmentId → 是否打印；不在清单内的附件不返回（行上为 null）。 */
    private Map<Long, Boolean> draftPrintFlags(Long productId) {
        String raw = workSpecMapper.readDraft(productId);
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            JsonNode entries = json.readTree(raw).path("draftAttachments");
            if (!entries.isArray()) return Map.of();
            Map<Long, Boolean> flags = new LinkedHashMap<>();
            for (JsonNode entry : entries) {
                JsonNode id = entry.path("attachmentId");
                if (!id.isNumber()) continue;
                JsonNode print = entry.get("print");
                flags.put(id.asLong(), print == null || print.isNull() ? Boolean.TRUE : print.asBoolean());
            }
            return flags;
        } catch (Exception e) {
            // 草稿 JSON 异常不阻断图片列表：打印列退化为「—」。
            return Map.of();
        }
    }

    /**
     * 刀模图在分页前按读模型归并，记录数与搜索均以图纸为单位。
     * 只合并同一刀模、非空图纸编号下唯一的 ORIGINAL + PRINT(PNG)；
     * 缺角色、重复候选或已用于产品/作业规范引用时保持独立，避免误配或吞掉可编辑引用。
     */
    private static Map<Long, Map<String, Object>> dieOriginalsByPreview(
            List<Map<String, Object>> attachments, Set<Long> referencedIds) {
        Map<DieDrawingKey, List<Map<String, Object>>> groups = new LinkedHashMap<>();
        for (Map<String, Object> attachment : attachments) {
            Long dieId = number(attachment.get("bizId"));
            String drawingNo = trim(Objects.toString(attachment.get("drawingNo"), ""));
            if (dieId == null || drawingNo.isEmpty()) continue;
            groups.computeIfAbsent(new DieDrawingKey(dieId, drawingNo), key -> new ArrayList<>())
                    .add(attachment);
        }
        Map<Long, Map<String, Object>> originals = new LinkedHashMap<>();
        for (List<Map<String, Object>> group : groups.values()) {
            if (group.size() != 2) continue;
            Map<String, Object> original = null;
            Map<String, Object> preview = null;
            for (Map<String, Object> attachment : group) {
                if ("ORIGINAL".equals(attachment.get("fileRole"))) original = attachment;
                if ("PRINT".equals(attachment.get("fileRole"))) preview = attachment;
            }
            if (original == null || preview == null) continue;
            Long originalId = number(original.get("id"));
            Long previewId = number(preview.get("id"));
            if (originalId == null || previewId == null || originalId.equals(previewId)
                    || referencedIds.contains(originalId) || referencedIds.contains(previewId)) continue;
            String mime = Objects.toString(preview.get("fileType"), "");
            String name = Objects.toString(preview.get("fileName"), "");
            if (!"image/png".equalsIgnoreCase(mime) && !name.toLowerCase(Locale.ROOT).endsWith(".png")) continue;
            originals.put(previewId, original);
        }
        return originals;
    }

    private record DieDrawingKey(Long dieId, String drawingNo) {
    }

    private Map<Long, Map<String, Object>> attachmentMeta(List<Long> ids) {
        Map<Long, Map<String, Object>> out = new LinkedHashMap<>();
        Set<Long> distinct = new LinkedHashSet<>(ids);
        distinct.remove(null);
        if (distinct.isEmpty()) return out;
        for (Map<String, Object> att : query.attachments(new ArrayList<>(distinct))) {
            Long id = number(att.get("id"));
            if (id != null) out.put(id, att);
        }
        return out;
    }

    private static String productCode(Map<String, Object> product) {
        return Objects.toString(product.get("productCode"), "");
    }

    private static String sourceLabel(String source) {
        return switch (source) {
            case "work_spec" -> "作业规范";
            case "product" -> "产品图集";
            case "die" -> "刀模";
            case "film" -> "菲林";
            case "style" -> "样式";
            default -> source;
        };
    }

    private static int priority(String source) {
        return switch (source) {
            case "work_spec" -> 0;
            case "product" -> 1;
            case "die" -> 2;
            case "film" -> 3;
            case "style" -> 4;
            default -> 9;
        };
    }

    private static boolean isImage(String fileType, String name) {
        String mime = fileType == null ? "" : fileType.toLowerCase(Locale.ROOT);
        if (mime.startsWith("image/")) return true;
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.matches(".*\\.(png|jpe?g|webp|gif|bmp|svg)$");
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static Integer integer(Object value) {
        if (value instanceof Number n) return n.intValue();
        if (value == null) return null;
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long number(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value == null) return null;
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private record Row(Long id, String name, String type, String source, String assocNo, Long size,
                       Integer width, Integer height, String fileType, String createdAt, int priority, Long sortOrder) {
    }
}
