package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** schema=1 工程要素白名单；单价、数量、金额、交期、币种不进入指纹。 */
@Component
@RequiredArgsConstructor
public class ConfirmationFingerprint {
    private final ObjectMapper json;
    public JsonNode parse(String raw) {
        try { return raw == null || raw.isBlank() ? json.createObjectNode() : json.readTree(raw); }
        catch (Exception e) { throw new BusinessException("确认工程资料格式错误"); }
    }
    public ObjectNode engineering(Map<String,Object> item, List<Map<String,Object>> specItems) {
        ObjectNode root=json.createObjectNode().put("schema",1);
        root.put("productId",((Number)item.get("productId")).longValue());
        root.put("specification",Objects.toString(item.get("specification"),"").trim());
        root.put("customerMaterialNo",Objects.toString(item.get("customerMaterialNo"),"").trim());
        var elements=root.putArray("elements");
        for (var row:specItems) {
            String type=Objects.toString(row.get("resourceType"),"");
            JsonNode snap=parse(Objects.toString(row.get("snapshot"),""));
            if ("DOCSET_JSON".equals(type)) {
                ObjectNode engineering=json.createObjectNode();
                engineering.set("productSpec",parse(snap.path("product").path("specJson").asText("{}")));
                // 完整规范包含商务信息与编制人等；只采纳客户确认有关的工程内容。
                for(String field:List.of("emboss","engineeringRequirements","dieRefs","dieRowRefs","notApplicable"))
                    engineering.set(field,snap.path("spec").path(field));
                for(String field:List.of("bom","routing","printingItems","materialSchemes"))
                    if(snap.has(field)) engineering.set(field,snap.get(field));
                elements.addObject().put("type",type).set("content",technical(engineering));
            } else if (Set.of("BOM","ROUTING","DRAWING","DOCSET_FILE").contains(type)) {
                ObjectNode value=elements.addObject().put("type",type);
                value.set("sourceId",json.valueToTree(row.get("sourceId")));
                value.set("content",technical(snap));
                value.put("hash",Objects.toString(row.get("contentHash"),""));
            }
        }
        return (ObjectNode)canonical(root);
    }
    /**
     * 未定版草稿的工程指纹（dev-20261216-020）：草稿 SPEC_JSON 是唯一依据，
     * 确认图等附件按附件ID/类型/哈希纳入，保证未发布也能判定且换图会使结论失效。
     */
    public ObjectNode draftEngineering(Map<String,Object> item, JsonNode spec) {
        ObjectNode root=json.createObjectNode().put("schema",1);
        root.put("productId",((Number)item.get("productId")).longValue());
        root.put("specification",Objects.toString(item.get("specification"),"").trim());
        root.put("customerMaterialNo",Objects.toString(item.get("customerMaterialNo"),"").trim());
        ObjectNode engineering=json.createObjectNode();
        for(String field:List.of("emboss","engineeringRequirements","dieRefs","dieRowRefs","notApplicable",
                "customerPrintAttachmentIds","structureFileId"))
            engineering.set(field,spec.path(field));
        var attachments=engineering.putArray("draftAttachments");
        for(JsonNode entry:spec.path("draftAttachments")) {
            if(!entry.isObject()) continue;
            ObjectNode frozen=attachments.addObject();
            frozen.put("attachmentId",entry.path("attachmentId").asLong());
            frozen.put("documentType",entry.path("documentType").asText(""));
            frozen.put("sha256",entry.path("sha256").asText(""));
            frozen.put("fileName",entry.path("fileName").asText(entry.path("displayName").asText("")));
            frozen.put("sortOrder",entry.path("sortOrder").asInt());
        }
        root.putArray("elements").addObject().put("type","SPEC_JSON").set("content",technical(engineering));
        return (ObjectNode)canonical(root);
    }
    /** 已发布工程树内也可能夹带成本及审计字段；这些字段不改变客户需确认的工程内容。 */
    private JsonNode technical(JsonNode node) {
        if(node.isObject()) {
            var result=json.createObjectNode();
            var omitted=Set.of("unitPrice","price","costPrice","totalCost","materialCost","laborCost",
                    "amount","totalAmount","taxAmount","currency","exchangeRate","deliveryDate",
                    "createBy","createTime","updateBy","updateTime","publishedBy","publishedAt",
                    "reviewedBy","reviewedAt","preparedById","preparedByName");
            node.fields().forEachRemaining(e->{if(!omitted.contains(e.getKey()))result.set(e.getKey(),technical(e.getValue()));});
            return canonical(result);
        }
        if(node.isArray()) { var result=json.createArrayNode();node.forEach(v->result.add(technical(v)));return result; }
        return node;
    }
    public JsonNode canonical(JsonNode value) {
        if(value.isObject()) {
            ObjectNode result=json.createObjectNode();
            var keys=new TreeSet<String>();value.fieldNames().forEachRemaining(keys::add);
            keys.forEach(k->result.set(k,canonical(value.get(k))));return result;
        }
        if(value.isArray()) {
            var values=new ArrayList<JsonNode>();value.forEach(v->values.add(canonical(v)));
            var result=json.createArrayNode();values.forEach(result::add);return result;
        }
        return value;
    }
    public String hash(JsonNode node) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(canonical(node).toString().getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
