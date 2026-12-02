package com.jjx.production.printing.kit;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多资源齐套与缺口闭环（dev-20261126-002）。
 * 口径：物料沿用现有缺料预检；网版按 P04 统一可用性（同版本已放行、未洗版、框未报废）。
 * 缺口按「工单/产品 + 工序行 + 资源」去重，复查仍缺才保留，满足即关闭。
 */
@Service
@RequiredArgsConstructor
public class PrintKitService {

    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final ScreenService screenService;
    private final com.jjx.inventory.service.InventoryAlertService alertService;
    private final com.jjx.event.EventPublisher eventPublisher;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.event.PrintingEventDelivery printingEvents;
    @org.springframework.beans.factory.annotation.Autowired private KitStyleQuery styleQuery;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkKitService inks;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmEngineeringService filmBindings;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmPlateService filmPlates;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmEngineeringQuery filmQuery;

    /** 产品级预检：产品关联图案的生效版本是否有可用网版。不冒充工单确认。 */
    public Map<String, Object> productPrecheck(long productId) {
        var rows = jdbc.queryForList("""
            SELECT a.artwork_id AS artworkId, a.artwork_no AS artworkNo, a.name AS artworkName,
                   a.default_version_id AS versionId, v.version_no AS versionNo
            FROM engineering_resource_product_rel r
            JOIN print_artwork a ON a.artwork_id = r.resource_id
            LEFT JOIN print_artwork_version v ON v.version_id = a.default_version_id
            WHERE r.resource_type='ARTWORK' AND r.product_id=? AND r.is_active=1
            ORDER BY a.artwork_no
            """, productId);
        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> gaps = new ArrayList<>();
        var versions=rows.stream().filter(row->row.get("versionId")!=null).map(row->((Number)row.get("versionId")).longValue()).toList();
        var counter=screenService.usablePlateCounter(versions);
        for (var row : rows) {
            long versionId = row.get("versionId") == null ? 0 : ((Number) row.get("versionId")).longValue();
            int usable = versionId > 0 ? counter.apply(versionId,null) : 0;
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("resourceType", "SCREEN_PLATE");
            item.put("need", 1);
            item.put("available", usable);
            item.put("gap", usable > 0 ? 0 : 1);
            items.add(item);
            if (usable == 0) gaps.add(item);
        }
        if(filmQuery!=null) {
            var modern=filmQuery.productBindings(productId);
            if(!modern.isEmpty())appendFilmRows(json.valueToTree(modern),items,gaps);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", productId);
        result.put("items", items);
        result.put("gaps", gaps);
        result.put("verified", !items.isEmpty());
        result.put("verificationMessage", items.isEmpty() ? "尚未关联菲林版本，网版需求未核验" : null);
        result.put("warnings", dieWarnings(productId));
        boolean inkVerified=true;
        if(inks!=null) {
            var ink=inks.checkProduct(productId);inkVerified=ink.verified();
            items.addAll(ink.checks());gaps.addAll(ink.gaps());
            result.put("inkVerified",ink.verified());result.put("inkMessage",ink.message());
        }
        result.put("ok", Boolean.TRUE.equals(result.get("verified")) && inkVerified && gaps.isEmpty());
        return result;
    }

    /** 工单级齐套：按工单绑定的规范快照逐工序核对网版；物料附现有预检结果。 */
    public Map<String, Object> orderKit(long orderId) {
        var orders = jdbc.queryForList("""
            SELECT o.order_id AS orderId, o.order_no AS orderNo, o.product_id AS productId,
                   o.work_spec_version_id AS specVersionId
            FROM production_order o WHERE o.order_id=?
            """, orderId);
        if (orders.isEmpty()) throw new BusinessException(404, "工单不存在");
        var order = orders.get(0);
        Long specVersionId = order.get("specVersionId") == null ? null : ((Number) order.get("specVersionId")).longValue();

        List<Map<String, Object>> checks = new ArrayList<>();
        List<Map<String, Object>> gaps = new ArrayList<>();
        boolean verified = false;
        boolean filmModel = false;
        if (specVersionId != null) {
            var snapshots = jdbc.queryForList("""
                SELECT snapshot_json FROM product_work_spec_item
                WHERE spec_version_id=? AND resource_type='DOCSET_JSON'
                """, specVersionId);
            if (snapshots.size() == 1) {
                try {
                    var snapshot = json.readTree(String.valueOf(snapshots.getFirst().get("snapshot_json")));
                    var printing = snapshot == null ? null : snapshot.get("printingItems");
                    verified = printing != null && printing.isArray();
                    if(verified)for(var row:printing)if(row.path("filmId").asLong()>0)filmModel=true;
                    var versions=new ArrayList<Long>();
                    if(verified) printing.forEach(row->{if(row.path("artworkVersionId").asLong()>0) versions.add(row.path("artworkVersionId").asLong());});
                    var counter=screenService.usablePlateCounter(versions);
                    var filmCounter=filmCopyCoverage(versions);
                    var releasedPlates = styleQuery==null ? java.util.List.<java.util.Map<String,Object>>of() : styleQuery.releasedPlates(versions);
                    java.util.Set<String> allPlateStyles = new java.util.LinkedHashSet<>();
                    java.util.Map<Long,java.util.Set<String>> plateStylesByVersion = new java.util.LinkedHashMap<>();
                    for (var plate : releasedPlates) {
                        var nos = styleQuery.styleNosOf(java.util.Objects.toString(plate.get("sourcesJson"), null));
                        allPlateStyles.addAll(nos);
                        plateStylesByVersion.computeIfAbsent(((Number) plate.get("versionId")).longValue(), key -> new java.util.LinkedHashSet<>()).addAll(nos);
                    }
                    java.util.Map<String,Long> styleOwner = new java.util.LinkedHashMap<>();
                    if (styleQuery!=null) for (var style : styleQuery.stylesOfVersions(versions)) {
                        String no = java.util.Objects.toString(style.get("styleNo"), "");
                        if (!no.isBlank()) styleOwner.putIfAbsent(no, ((Number) style.get("artworkId")).longValue());
                    }
                    java.util.Set<Long> copyCoveredArtworks = styleQuery==null ? java.util.Set.of() : styleQuery.artworksWithAvailableCopy(styleOwner.values());
                    java.util.Set<String> reportedStyleGaps = new java.util.HashSet<>();
                    if(verified && filmBindings!=null) {
                        var modern=json.createArrayNode();
                        for(var row:printing)if(row.path("filmId").asLong()>0)modern.add(row);
                        if(!modern.isEmpty())appendFilmRows(modern,checks,gaps);
                    }
                    if (verified) for (var row : printing) {
                        if(row.path("filmId").asLong()>0)continue;
                        long versionId = row.path("artworkVersionId").asLong();
                        long routingItemId = row.path("routingItemId").asLong();
                        if (versionId <= 0 || routingItemId <= 0 || !row.path("requirements").isObject()) {
                            verified = false;
                            continue;
                        }
                        int usable = counter.apply(versionId, row.get("requirements").toString());
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("resourceType", "SCREEN_PLATE");
                        item.put("routingItemId", routingItemId);
                        item.put("processName", row.path("processName").asText(""));
                        item.put("resourceKey", String.valueOf(versionId) + (row.get("requirements").has("styles")
                            ? ":"+com.jjx.common.utils.Sha256Utils.ofText(row.get("requirements").path("styles").toString()).substring(0,16) : ""));
                        item.put("resourceCode", row.path("artworkNo").asText(""));
                        item.put("resourceName", row.path("artworkVersionNo").asText(""));
                        item.put("need", 1);
                        item.put("available", usable);
                        item.put("gap", usable > 0 ? 0 : 1);
                        item.put("unit", "张");
                        checks.add(item);
                        if (usable == 0) gaps.add(item);
                        int usableCopies = filmCounter.getOrDefault(versionId, 0);
                        if (usableCopies == 0) {
                            Map<String, Object> filmItem = new LinkedHashMap<>();
                            filmItem.put("resourceType", "FILM_COPY");
                            filmItem.put("routingItemId", routingItemId);
                            filmItem.put("processName", row.path("processName").asText(""));
                            filmItem.put("resourceKey", "FILM:" + versionId);
                            filmItem.put("resourceCode", row.path("artworkNo").asText(""));
                            filmItem.put("resourceName", row.path("artworkVersionNo").asText(""));
                            // 样式口径（dev-20261201-022）：需求样式数即缺口需求量；当前实体片按图案覆盖，
                            // 出片即覆盖该图案全部样式，故“图案没有可用片”等价于“这些样式都没有可用片”。
                            int requiredStyleCount = styleCountOf(row.get("requirements"));
                            filmItem.put("need", requiredStyleCount > 0 ? requiredStyleCount : 1);
                            filmItem.put("available", usableCopies);
                            filmItem.put("gap", 1);
                            filmItem.put("unit", "张");
                            checks.add(filmItem);
                            gaps.add(filmItem);
                        }
                        if (!appendStyleRows(checks, gaps, reportedStyleGaps, row, versionId, routingItemId,
                                plateStylesByVersion, allPlateStyles, styleOwner, copyCoveredArtworks)) verified=false;
                    }
                } catch (com.fasterxml.jackson.core.JsonProcessingException | BusinessException error) {
                    verified = false;
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderId", orderId);
        result.put("orderNo", order.get("orderNo"));
        result.put("productId", order.get("productId"));
        result.put("checks", checks);
        result.put("gaps", gaps);
        result.put("verified", verified);
        result.put("bindingModel",filmModel?"FILM":"LEGACY");
        result.put("verificationMessage", verified ? null : "规范印刷快照缺失或不完整，网版需求未核验");
        result.put("warnings", dieWarnings(((Number) order.get("productId")).longValue()));
        boolean inkVerified = true;
        if (inks != null) {
            var ink = inks.checkOrder(orderId);
            inkVerified = ink.verified();
            checks.addAll(ink.checks());gaps.addAll(ink.gaps());
            result.put("inkVerified",ink.verified());result.put("inkMessage",ink.message());
        }
        result.put("ok", verified && inkVerified && gaps.isEmpty());
        try {
            result.put("materials", alertService.previewOrderShortage(orderId));
        } catch (Exception error) {
            result.put("materials", null);
            result.put("materialsWarning", "物料预检失败，物料齐套未核验");
        }
        return result;
    }

    /**
     * 未回片口径（dev-20261201-018）：按「该版本的图案是否已有覆盖它的可用实体片」判断。
     * 全部单表查询 + 批量 IN 组装：版本→图案、图案→实体片、实体片可用性。
     */
    /**
     * 样式口径缺口（dev-20261202-001）：需求样式优先取规范要求，其次取该版本已放行网版的来源样式；
     * 每个样式分别判缺版（无已放行网版覆盖）与缺片（无可用实体片覆盖），同一缺口只记一次。
     */
    private boolean appendStyleRows(List<Map<String,Object>> checks, List<Map<String,Object>> gaps, Set<String> reported,
                                 com.fasterxml.jackson.databind.JsonNode row, long versionId, long routingItemId,
                                 Map<Long,Set<String>> plateStylesByVersion, Set<String> allPlateStyles,
                                 Map<String,Long> styleOwner, Set<Long> copyCoveredArtworks) {
        Set<String> required = new LinkedHashSet<>();
        var styles = row.path("requirements").get("styles");
        if (styles != null && styles.isArray())
            for (var style : styles) { String no = style.path("styleNo").asText(""); if (!no.isBlank()) required.add(no); }
        if (required.isEmpty()) required.addAll(plateStylesByVersion.getOrDefault(versionId, Set.of()));
        if (required.isEmpty()) return true;
        boolean judged = true;
        for (String styleNo : required) {
            Long artworkId = styleOwner.get(styleNo);
            if (artworkId == null) { judged = false; continue; } // 样式归属未知：不算缺口，改由 verified=false 表达未核验
            boolean plateOk = allPlateStyles.contains(styleNo);
            boolean copyOk = copyCoveredArtworks.contains(artworkId);
            if (plateOk && copyOk) continue;
            String gapType = plateOk ? "FILM_COPY" : "SCREEN_PLATE";
            if (!reported.add(gapType + ":" + styleNo)) continue;
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("resourceType", gapType);
            item.put("routingItemId", routingItemId);
            item.put("processName", row.path("processName").asText(""));
            item.put("styleNo", styleNo);
            item.put("resourceKey", gapType + ":" + styleNo);
            item.put("resourceCode", row.path("artworkNo").asText(""));
            item.put("resourceName", row.path("artworkVersionNo").asText(""));
            item.put("need", 1);
            item.put("available", 0);
            item.put("gap", 1);
            item.put("unit", "项");
            checks.add(item);
            gaps.add(item);
        }
        return judged;
    }
    /** 新模型只按冻结样式核验；已发布要求不回查当前档案/样式来改写历史。 */
    private void appendFilmRows(com.fasterxml.jackson.databind.JsonNode rows,List<Map<String,Object>> checks,List<Map<String,Object>> gaps) {
        var evaluator=filmPlates.evaluator();Set<Long> needed=new LinkedHashSet<>();
        List<com.fasterxml.jackson.databind.node.ObjectNode> bindings=new ArrayList<>();
        for(var row:rows) {
            var raw=row.path("filmStyleJson");
            var binding=filmBindings.frozen(row.path("filmId").asLong(),raw.isTextual()?raw.asText():raw.toString());
            bindings.add(binding);needed.addAll(filmPlates.styleIds(binding));
        }
        Set<Long> copies=filmPlates.availableCopies(needed);int index=0;
        for(var row:rows) {
            var binding=bindings.get(index++);var raw=row.path("requirements");
            var requirements=screenService.validateRequirements(raw.isTextual()?raw.asText():raw.toString());
            for(var style:binding.path("styles")) {
                long id=style.path("styleId").asLong();var single=binding.deepCopy();single.putArray("styles").add(style);
                int boards=evaluator.apply(single,requirements).size();
                for(String type:List.of("SCREEN_PLATE","FILM_COPY")) {
                    boolean available=type.equals("SCREEN_PLATE")?boards>0:copies.contains(id);
                    var item=new LinkedHashMap<String,Object>();item.put("resourceType",type);item.put("routingItemId",row.path("routingItemId").asLong());
                    item.put("processName",row.path("processName").asText());item.put("styleId",id);item.put("styleNo",style.path("styleNo").asText());
                    item.put("resourceKey",type+":STYLE:"+id);item.put("resourceCode",binding.path("filmNo").asText());
                    item.put("resourceName",style.path("name").asText());item.put("need",1);item.put("available",available?1:0);item.put("gap",available?0:1);item.put("unit","项");
                    checks.add(item);if(!available)gaps.add(item);
                }
            }
        }
    }

    /** 批量 IN 的占位符，避免在 SQL 里拼字符串值。 */
    private static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    private Map<Long, Integer> filmCopyCoverage(List<Long> versionIds) {
        if (versionIds.isEmpty()) return Map.of();
        Map<Long, Long> artworkOfVersion = new LinkedHashMap<>();
        for (var row : jdbc.queryForList("SELECT version_id AS versionId, artwork_id AS artworkId "
                + "FROM print_artwork_version WHERE version_id IN (" + marks(versionIds.size()) + ")",
                versionIds.toArray()))
            artworkOfVersion.put(((Number) row.get("versionId")).longValue(), ((Number) row.get("artworkId")).longValue());
        if (artworkOfVersion.isEmpty()) return Map.of();
        List<Long> artworkIds = artworkOfVersion.values().stream().distinct().toList();
        Map<Long, List<Long>> copiesOfArtwork = new LinkedHashMap<>();
        for (var row : jdbc.queryForList("SELECT artwork_id AS artworkId, copy_id AS copyId "
                + "FROM print_film_copy_pattern WHERE artwork_id IN (" + marks(artworkIds.size()) + ")",
                artworkIds.toArray()))
            copiesOfArtwork.computeIfAbsent(((Number) row.get("artworkId")).longValue(), key -> new ArrayList<>())
                    .add(((Number) row.get("copyId")).longValue());
        if (copiesOfArtwork.isEmpty()) return Map.of();
        List<Long> copyIds = copiesOfArtwork.values().stream().flatMap(List::stream).distinct().toList();
        Set<Long> available = new LinkedHashSet<>(jdbc.queryForList("SELECT film_id FROM print_film_copy WHERE film_id IN ("
                + marks(copyIds.size()) + ") AND status IN ('AVAILABLE','REMAINING')", Long.class, copyIds.toArray()));
        Map<Long, Integer> coverage = new LinkedHashMap<>();
        artworkOfVersion.forEach((versionId, artworkId) -> {
            int usable = 0;
            for (Long copyId : copiesOfArtwork.getOrDefault(artworkId, List.of())) if (available.contains(copyId)) usable++;
            coverage.put(versionId, usable);
        });
        return coverage;
    }

    /** 需求样式数：规范快照印刷行 requirements.styles[].styleNo 去重计数；没有样式返回 0。 */
    private static int styleCountOf(Object requirements) {
        if (!(requirements instanceof com.fasterxml.jackson.databind.JsonNode node) || node == null) return 0;
        var styles = node.get("styles");
        if (styles == null || !styles.isArray()) return 0;
        java.util.Set<String> nos = new java.util.LinkedHashSet<>();
        for (var style : styles) {
            String no = style.path("styleNo").asText("");
            if (!no.isBlank()) nos.add(no);
        }
        return nos.size();
    }

    /** 刀模只提供产品关联资料提示，不把未关联直接认定为必需刀模缺失。 */
    private List<String> dieWarnings(long productId) {
        var dies = jdbc.queryForList("""
            SELECT d.die_no,d.status FROM engineering_resource_product_rel r
            JOIN engineering_die d ON d.die_id=r.resource_id AND d.del_flag='0'
            WHERE r.resource_type='DIE' AND r.product_id=? AND r.is_active=1 ORDER BY d.die_no
            """, productId);
        if (dies.isEmpty()) return List.of();
        return dies.stream().filter(die -> !"AVAILABLE".equals(die.get("status")))
                .map(die -> "刀模 " + die.get("die_no") + " 当前不可用，请核实；此提示不拦截网版齐套").toList();
    }

    /** 复查：重算并同步缺口台账（仍缺保留、满足关闭）。 */
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public Map<String, Object> recheck(long orderId) {
        Map<String, Object> kit = orderKit(orderId);
        boolean legacyVerified=Boolean.TRUE.equals(kit.get("verified"));
        boolean inkVerified=Boolean.TRUE.equals(kit.get("inkVerified"));
        if (!legacyVerified && !inkVerified)
            throw new BusinessException(422, "规范印刷资料未核验，不能更新或关闭缺口台账");
        String resourceScope=legacyVerified?(inkVerified?"'SCREEN_PLATE','FILM_COPY','INK'":"'SCREEN_PLATE','FILM_COPY'"):"'INK'";
        String operator = SecurityUtils.getUsername();
        List<Map<String, Object>> gaps = (List<Map<String, Object>>) kit.getOrDefault("gaps", List.of());
        List<String> keys = new ArrayList<>();
        for (var gap : gaps) {
            boolean ink="INK".equals(gap.get("resourceType"));
            if ((ink&&!inkVerified)||(!ink&&!legacyVerified)) continue;
            String resourceKey = String.valueOf(gap.get("resourceKey"));
            keys.add(gap.get("routingItemId") + ":" + resourceKey);
            jdbc.update("""
                INSERT INTO print_kit_shortage(scope, order_id, product_id, routing_item_id, process_name,process_refs_json,
                       resource_type, resource_key, resource_code, resource_name, need_qty, available_qty, gap_qty,
                       unit, status, first_found_at, last_check_at, create_by, create_time)
                VALUES('ORDER', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NOW(3), NOW(3), ?, NOW(3))
                ON DUPLICATE KEY UPDATE need_qty=VALUES(need_qty), available_qty=VALUES(available_qty),
                       gap_qty=VALUES(gap_qty),process_name=VALUES(process_name),process_refs_json=VALUES(process_refs_json),
                       last_check_at=NOW(3), update_by=VALUES(create_by), update_time=NOW(3)
                """, orderId, kit.get("productId"),
                gap.get("routingItemId") == null ? 0 : gap.get("routingItemId"),
                gap.get("processName"),json.valueToTree(processRefs(gap)).toString(),gap.get("resourceType"), resourceKey, gap.get("resourceCode"), gap.get("resourceName"),
                1, gap.get("available"), gap.get("gap"), gap.get("unit"), operator);
        }
        if (keys.isEmpty()) {
            jdbc.update("""
                UPDATE print_kit_shortage SET status=1, closed_reason='复查已满足', closed_by=?, closed_at=NOW(3),
                       last_check_at=NOW(3), update_time=NOW(3)
                WHERE scope='ORDER' AND order_id=? AND status=0 AND resource_type IN (
                """ + resourceScope + ")", operator, orderId);
        } else {
            String placeholders = String.join(",", java.util.Collections.nCopies(keys.size(), "?"));
            List<Object> args = new ArrayList<>();
            args.add(operator);
            args.add(orderId);
            args.addAll(keys);
            jdbc.update("""
                UPDATE print_kit_shortage SET status=1, closed_reason='复查已满足', closed_by=?, closed_at=NOW(3),
                       last_check_at=NOW(3), update_time=NOW(3)
                WHERE scope='ORDER' AND order_id=? AND status=0 AND resource_type IN (
                """ + resourceScope + ") AND CONCAT(routing_item_id,':',resource_key) NOT IN (" + placeholders + ")",
                    args.toArray());
        }
        // 通知：同一缺口只在首次（last_notified_at 为空）通知一次，重复复查不重复打扰
        var pending = jdbc.queryForList("""
            SELECT id FROM print_kit_shortage
            WHERE scope='ORDER' AND order_id=? AND status=0 AND last_notified_at IS NULL
            """, orderId);
        if (!pending.isEmpty() && printingEvents!=null) {
            var ids=pending.stream().map(row->((Number)row.get("id")).longValue()).sorted().toList();
            var body=com.jjx.event.EventPublishSupport.payload("printing",orderId,String.valueOf(kit.get("orderNo")));
            body.put("gapCount",ids.size());body.put("orderId",orderId);body.put("shortageIds",ids);
            printingEvents.queue("printing.kit.shortage",orderId,"kit:"+ids,body);
        } else if(pending.isEmpty() && keys.isEmpty() && printingEvents!=null) {
            printingEvents.complete(List.of("printing.kit.shortage"),orderId,operator);
        }
        return kit;
    }

    public List<Map<String, Object>> shortages(Long orderId, Integer status) {
        StringBuilder sql = new StringBuilder("""
            SELECT id, scope, order_id AS orderId, order_no AS orderNo, product_id AS productId,
                   routing_item_id AS routingItemId, process_name AS processName, resource_type AS resourceType,
                   resource_key AS resourceKey, resource_code AS resourceCode, resource_name AS resourceName,
                   need_qty AS needQty, available_qty AS availableQty, gap_qty AS gapQty, unit, status,
                   owner, first_found_at AS firstFoundAt, last_check_at AS lastCheckAt,
                   closed_reason AS closedReason,process_refs_json AS processRefsJson
            FROM print_kit_shortage WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (orderId != null) {
            sql.append(" AND order_id=?");
            args.add(orderId);
        }
        if (status != null) {
            sql.append(" AND status=?");
            args.add(status);
        }
        sql.append(" ORDER BY status, last_check_at DESC, id DESC LIMIT 200");
        var rows=jdbc.queryForList(sql.toString(), args.toArray());
        for(var row:rows) {
            Object raw=row.remove("processRefsJson");
            if(raw==null) row.put("processRefs",processRefs(row));
            else try {row.put("processRefs",json.readTree(raw.toString()));}
            catch(com.fasterxml.jackson.core.JsonProcessingException error) {throw new BusinessException("缺口工序归属记录格式无效");}
        }
        return rows;
    }

    private Object processRefs(Map<String,Object> row) {
        if(row.get("processRefs")!=null) return row.get("processRefs");
        var reference=new LinkedHashMap<String,Object>();reference.put("routingItemId",row.get("routingItemId"));reference.put("processName",row.get("processName"));
        return List.of(reference);
    }

    @Transactional(rollbackFor = Exception.class)
    public void close(long id, String reason) {
        String operator = SecurityUtils.getUsername();
        int rows = jdbc.update("""
            UPDATE print_kit_shortage SET status=1, closed_reason=?, closed_by=?, closed_at=NOW(3), update_time=NOW(3)
            WHERE id=? AND status=0
            """, reason == null ? "人工关闭" : reason, operator, id);
        if (rows == 0) throw new BusinessException(404, "缺口不存在或已关闭");
    }
}
