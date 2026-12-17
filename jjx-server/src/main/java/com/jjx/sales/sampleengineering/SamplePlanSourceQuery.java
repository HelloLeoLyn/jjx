package com.jjx.sales.sampleengineering;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.entity.SalesSampleProcess;
import com.jjx.sales.domain.vo.SampleProductPlanVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;

/** Published-source read model: indexed single-table reads, never live BOM/routing joins. */
@Component
@RequiredArgsConstructor
public class SamplePlanSourceQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public SampleProductPlanVO productPlan(long productId, long orderId, int round) {
        var versions = jdbc.queryForList("SELECT id,version_no FROM product_work_spec_version WHERE product_id=? AND status='PUBLISHED' AND deleted=0 ORDER BY published_at DESC,id DESC LIMIT 1", productId);
        if (versions.isEmpty()) return unavailable("该产品没有已发布作业规范，不能带出成品方案");
        var version = versions.getFirst(); long id = ((Number)version.get("id")).longValue();
        return fromSnapshot(productId, orderId, round, id, String.valueOf(version.get("version_no")), snapshot(id));
    }
    private JsonNode snapshot(long id) {
        var rows = jdbc.queryForList("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=? AND resource_type='DOCSET_JSON' ORDER BY id LIMIT 1", String.class, id);
        if (rows.isEmpty()) return json.nullNode();
        try { return json.readTree(rows.getFirst()); }
        catch (Exception ex) { throw new BusinessException("已发布作业规范完整快照无法读取"); }
    }
    public ObjectNode source(long productId, long versionId) {
        var versions = jdbc.queryForList("SELECT id,version_no FROM product_work_spec_version WHERE id=? AND product_id=? AND status='PUBLISHED' AND deleted=0", versionId, productId);
        if (versions.isEmpty()) throw new BusinessException("来源不是该产品的已发布作业规范");
        var plan = fromSnapshot(productId, 0L, 1, versionId, String.valueOf(versions.getFirst().get("version_no")), snapshot(versionId));
        if (!Boolean.TRUE.equals(plan.getEligible())) throw new BusinessException(plan.getReason());
        try { return (ObjectNode)json.readTree(plan.getSourceJson()); }
        catch (Exception ex) { throw new BusinessException("方案来源快照无法读取"); }
    }
    public SampleProductPlanVO fromSnapshot(long productId, long orderId, int round, long versionId, String versionNo, JsonNode doc) {
        if (doc.path("productId").asLong(doc.path("product").path("productId").asLong()) != productId
                || !doc.path("bom").path("items").isArray() || !doc.path("routing").path("items").isArray())
            return unavailable("该已发布版本缺少完整BOM/路线快照，不能用现行资料补拼");
        JsonNode bom = doc.path("bom"), route = doc.path("routing"), basis = doc.path("basis");
        long bomId = basis.path("bomId").asLong(bom.path("bomId").asLong());
        long routeId = basis.path("routingId").asLong(route.path("routingId").asLong());
        String bv = basis.path("bomVersion").asText(bom.path("bomVersion").asText(""));
        String rv = basis.path("routingVersion").asText(route.path("routingVersion").asText(""));
        if ((bom.hasNonNull("bomId") && bom.path("bomId").asLong()!=bomId)
                || (route.hasNonNull("routingId") && route.path("routingId").asLong()!=routeId))
            return unavailable("发布快照的BOM/路线引用与正文不一致，不能带出");
        if (bomId <= 0 || routeId <= 0 || bv.isBlank() || rv.isBlank()) return unavailable("该已发布版本缺少BOM/路线来源ID或版本，不能带出");
        var vo = new SampleProductPlanVO(); vo.setEligible(true); vo.setProductId(productId);
        vo.setProductCode(doc.path("productCode").asText(doc.path("product").path("productCode").asText(null)));
        vo.setProductName(doc.path("productName").asText(doc.path("product").path("productName").asText(null)));
        vo.setBomId(bomId); vo.setBomVersion(bv); vo.setRoutingId(routeId); vo.setRoutingVersion(rv);
        vo.setWorkSpecVersionId(versionId); vo.setWorkSpecVersionNo(versionNo);
        ObjectNode source = json.createObjectNode(); source.put("type", "PRODUCT"); source.put("productId", productId); source.put("productCode", vo.getProductCode()); source.put("productName", vo.getProductName());
        source.put("bomId", bomId); source.put("bomVersion", bv); source.put("routingId", routeId); source.put("routingVersion", rv); source.put("workSpecVersionId", versionId); source.put("workSpecVersionNo", versionNo);
        vo.setSourceJson(source.toString());
        List<Map<String,Object>> materials = new ArrayList<>(); collectMaterials(bom.path("items"), doc.path("spec"), materials);
        vo.setUnlinkedMaterials(materials); vo.setMaterialCount(materials.size());
        List<SalesSampleProcess> rows = new ArrayList<>(); int order = 0;
        for (JsonNode parent : route.path("items")) collectProcesses(parent, ++order, orderId, round, rows);
        for (var row : rows) {
            var refs = materials.stream().filter(m -> ((List<?>)m.get("projectIds")).contains(row.getStdProcessId())).map(m -> m.get("dieBinding")).filter(Objects::nonNull).distinct().toList();
            if (refs.size() == 1) row.setDieBindingJson(json.valueToTree(refs.getFirst()).toString());
        }
        vo.setRows(rows); vo.setProcessCount(rows.size()); return vo;
    }
    private void collectMaterials(JsonNode items, JsonNode spec, List<Map<String,Object>> out) {
        for (JsonNode item : items) {
            Map<String,Object> row = new LinkedHashMap<>();
            for (String[] field : new String[][]{{"name","materialName"},{"spec","specification"},{"qty","quantity"},{"baseQty","baseQty"},{"moduleQty","moduleQty"},{"unit","unit"},{"materialId","materialId"},{"materialCode","materialCode"},{"split","split"},{"isCommon","isCommon"},{"processId","processId"},{"layerName","layerName"}})
                row.put(field[0], item.hasNonNull(field[1]) ? json.convertValue(item.get(field[1]), Object.class) : null);
            List<Long> projects = new ArrayList<>();
            if (item.path("projectIds").isArray()) { for (var id : item.path("projectIds")) projects.add(id.asLong()); }
            else if (item.path("processId").asLong() > 0) projects.add(item.path("processId").asLong());
            row.put("projectIds", projects);
            String key = String.join("|", item.path("materialCode").asText("").trim(), item.path("layer").asText("").trim(), item.path("processName").asText("").trim());
            JsonNode die = spec.path("dieRowRefs").path(key);
            if (!die.hasNonNull("dieId")) {
                var candidates = new LinkedHashMap<Long,JsonNode>();
                for (var group : spec.path("projectMaterials")) {
                    if (item.path("processId").asLong()>0 && group.path("processId").asLong()!=item.path("processId").asLong()) continue;
                    for (var material : group.path("materials")) {
                        if (!item.hasNonNull("materialCode") || !item.path("materialCode").asText().equals(material.path("materialCode").asText())) continue;
                        if (!item.path("layer").asText("").equals(material.path("layer").asText(""))) continue;
                        String rowKey=String.join("|",material.path("materialCode").asText("").trim(),material.path("layer").asText("").trim(),group.path("projectName").asText("").trim());
                        JsonNode ref=spec.path("dieRowRefs").path(rowKey);
                        if (!ref.hasNonNull("dieId")) ref=spec.path("dieRefs").path(group.path("groupKey").asText(""));
                        if (ref.path("dieId").asLong()>0) candidates.put(ref.path("dieId").asLong(),ref);
                    }
                }
                if (candidates.size()>1) throw new BusinessException("来源BOM材料【"+item.path("materialCode").asText()+"】对应多把项目刀模，请先核对项目行，不能静默丢弃关联");
                if (!candidates.isEmpty()) die=candidates.values().iterator().next();
            }
            if (die.path("dieId").asLong() > 0) { ObjectNode binding = die.deepCopy(); binding.put("mode", "DIE"); row.put("dieBinding", json.convertValue(binding, Map.class)); }
            out.add(row); if (item.path("children").isArray()) collectMaterials(item.path("children"), spec, out);
        }
    }
    private void collectProcesses(JsonNode item, int order, long orderId, int round, List<SalesSampleProcess> out) {
        if (item.path("children").isArray() && !item.path("children").isEmpty()) { for (var child : item.path("children")) collectProcesses(child, order, orderId, round, out); return; }
        var row = new SalesSampleProcess(); row.setOrderId(orderId); row.setRoundNo(round); row.setProcessOrder(order); row.setStatus(com.jjx.sales.enums.SampleProcessStatusEnum.PENDING.getValue());
        row.setMajorCategory(item.path("majorCategory").asText("ASSEMBLY")); row.setProcessName(item.path("processName").asText()); row.setStdProcessId(item.path("processId").asLong() > 0 ? item.path("processId").asLong() : null);
        row.setProcessCategory(item.path("processCategory").asText(null)); row.setProcessNote(item.path("workInstruction").asText(null)); row.setRemark(item.path("remark").asText(null)); row.setIndexNumber(item.hasNonNull("indexNumber") ? item.get("indexNumber").asInt() : null);
        row.setHasIndex(item.path("hasIndex").asInt()); row.setCustomProcessParams(textJson(item.get("customProcessParams")));
        row.setArtworkVersionId(item.path("artworkVersionId").asLong() > 0 ? item.path("artworkVersionId").asLong() : null);
        row.setFilmId(item.path("filmId").asLong() > 0 ? item.path("filmId").asLong() : null); row.setFilmStyleJson(textJson(item.get("filmStyleJson"))); row.setPrintRequirements(textJson(item.get("printRequirements")));
        row.setDefaultPlateId(item.path("defaultPlateId").asLong() > 0 ? item.path("defaultPlateId").asLong() : null); out.add(row);
    }
    private String textJson(JsonNode n) { return n == null || n.isNull() ? null : n.isTextual() ? n.asText() : n.toString(); }
    private SampleProductPlanVO unavailable(String reason) { var vo = new SampleProductPlanVO(); vo.setEligible(false); vo.setReason(reason); vo.setRows(List.of()); vo.setUnlinkedMaterials(List.of()); vo.setProcessCount(0); vo.setMaterialCount(0); return vo; }
}
