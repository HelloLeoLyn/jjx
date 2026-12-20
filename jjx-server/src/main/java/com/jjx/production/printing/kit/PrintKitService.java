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
    @org.springframework.beans.factory.annotation.Autowired private DieUsageWarningQuery dieUsageWarnings;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final ScreenService screenService;
    private final com.jjx.inventory.service.InventoryAlertService alertService;
    private final com.jjx.event.EventPublisher eventPublisher;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.event.PrintingEventDelivery printingEvents;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkKitService inks;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmEngineeringService filmBindings;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmPlateService filmPlates;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmEngineeringQuery filmQuery;
    @org.springframework.beans.factory.annotation.Autowired private StyleGateService styleGate;
    @org.springframework.beans.factory.annotation.Autowired private PrintPlateMatchService plateMatch;

    /** 产品级预检：产品关联图案的生效版本是否有可用网版。不冒充工单确认。 */
    public Map<String, Object> productPrecheck(long productId) {
        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> gaps = new ArrayList<>();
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
        boolean retiredModel = false;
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
                    if(verified) {
                        for(var row:printing)if(row.path("filmId").asLong()<=0)retiredModel=true;
                        if(retiredModel)verified=false;
                        else if(!printing.isEmpty()) {
                            if(filmBindings==null)verified=false;
                            else appendFilmRows(printing,checks,gaps);
                        }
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
        result.put("bindingModel",retiredModel?"RETIRED":filmModel?"FILM":"LEGACY");
        result.put("verificationMessage", verified ? null : "规范印刷快照缺失或不完整，网版需求未核验");
        List<String> warnings = new ArrayList<>(dieWarnings(((Number) order.get("productId")).longValue()));
        if (styleGate != null) warnings.addAll(styleGate.disabledStyleWarnings(orderId));
        result.put("warnings", warnings);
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
            long requiredVersionId=binding.path("versionId").asLong(0);
            int requiredVersionNo=binding.path("versionNo").asInt(0);
            for(var style:binding.path("styles")) {
                long id=style.path("styleId").asLong();var single=binding.deepCopy();single.putArray("styles").add(style);
                // 候选唯一直接采用；多候选按固定规则取一张并回传候选数；历史绑定保持按样式解释。
                var match=plateMatch==null?null:plateMatch.match(single,requirements,evaluator);
                for(String type:List.of("SCREEN_PLATE","FILM_COPY")) {
                    // 021 最终可用资源原则：网版可用即视为覆盖菲林/样式，不单独要求菲林实体片；
                    // 无可用网版按缺版/需补版处理，不再把菲林片作为第二道独立缺口重复校验。
                    boolean screenAvailable=match!=null?match.matched():!evaluator.apply(single,requirements).isEmpty();
                    boolean available;
                    boolean gapRequired;
                    if(type.equals("SCREEN_PLATE")) { available=screenAvailable; gapRequired=!screenAvailable; }
                    else { available=screenAvailable||copies.contains(id); gapRequired=false; }
                    var item=new LinkedHashMap<String,Object>();item.put("resourceType",type);item.put("routingItemId",row.path("routingItemId").asLong());
                    item.put("processName",row.path("processName").asText());item.put("styleId",id);item.put("styleNo",style.path("styleNo").asText());
                    item.put("resourceKey",type+":STYLE:"+id);item.put("resourceCode",binding.path("filmNo").asText());
                    item.put("resourceName",style.path("name").asText());item.put("need",1);item.put("available",available?1:0);
                    item.put("gap",gapRequired?1:0);item.put("unit","项");
                    if(type.equals("FILM_COPY")) item.put("coveredByScreen",screenAvailable);
                    if(requiredVersionId>0)item.put("filmVersionId",requiredVersionId);
                    if(requiredVersionNo>0)item.put("filmVersionNo",requiredVersionNo);
                    if(type.equals("SCREEN_PLATE")&&match!=null) {
                        item.put("versionSource",requiredVersionId>0?"FILM_VERSION":"LEGACY_BINDING");
                        item.put("candidateCount",match.candidateCount());
                        item.put("versionMatchedCount",match.versionMatchedCount());
                        item.put("versionMismatchCount",match.mismatchCount());
                        item.put("versionUnknownCount",match.unknownVersionCount());
                        if(match.matched()) {
                            item.put("plateId",match.plate().get("plateId"));item.put("plateNo",match.plate().get("plateNo"));
                            item.put("plateVersionId",match.plateVersionId());item.put("plateVersionNo",match.plateVersionNo());
                            item.put("selection",match.versionMatchedCount()>1?"RULE":"UNIQUE");
                            item.put("selectionNote",match.versionMatchedCount()>1?"多候选按「覆盖样式最少、登记最早」采用":"候选唯一直接采用");
                        } else {
                            item.put("state",match.state());item.put("reason",plateGapReason(match,requiredVersionNo));
                        }
                    }
                    checks.add(item);if(gapRequired)gaps.add(item);
                }
            }
        }
    }

    /** 缺版原因：区分「完全没有可用版」和「有版但来源版本不一致」，避免把其他版本静默当成可用。 */
    private String plateGapReason(PrintPlateMatchService.Match match,int requiredVersionNo) {
        if(match==null||match.candidateCount()==0)return "没有已放行的可用网版";
        if("VERSION_MISMATCH".equals(match.state())) {
            StringBuilder reason=new StringBuilder("已有 ").append(match.candidateCount()).append(" 个可用网版，但来源版本与路线冻结版本");
            if(requiredVersionNo>0)reason.append(" V").append(requiredVersionNo);
            reason.append(" 不一致（其他版本 ").append(match.mismatchCount())
                    .append(" 个、来源版本未记录 ").append(match.unknownVersionCount())
                    .append(" 个），未自动采用；请按冻结版本出片晒版");
            return reason.toString();
        }
        return "没有已放行的可用网版";
    }

    /** 批量 IN 的占位符，避免在 SQL 里拼字符串值。 */
    private static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    /** 开工跳过核对用：按工单取产品关联刀模提醒（不可用/在借）。 */
    public List<String> dieWarningsForOrder(long orderId) {
        var rows = jdbc.queryForList("SELECT product_id FROM production_order WHERE order_id=?", orderId);
        if (rows.isEmpty() || rows.getFirst().get("product_id") == null) return List.of();
        return dieWarnings(((Number) rows.getFirst().get("product_id")).longValue());
    }

    /** 刀模只提供产品关联资料提示，不把未关联直接认定为必需刀模缺失。 */
    private List<String> dieWarnings(long productId) {
        var warnings = new ArrayList<String>();
        for (var die : dieUsageWarnings.byProduct(productId)) {
            if (!com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus.AVAILABLE.name().equals(die.status()))
                warnings.add("刀模 " + die.dieNo() + " 当前不可用，请核实；此提示不拦截网版齐套");
            for (var usage : die.borrowed()) warnings.add("刀模 " + die.dieNo() + " 仍在借；借用人：" + usage.borrower()
                    + "，预计归还：" + (usage.dueDate() == null ? "未填写" : usage.dueDate()) + "；此提示不拦截网版齐套");
        }
        return warnings;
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
