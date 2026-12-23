package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.*;

/** 新快照只认明确版本身份；旧 FILM 快照继续由 FilmEngineeringService 解释。 */
@Component
@RequiredArgsConstructor
public class FilmVersionSnapshot {
    public static final String MODEL = "FILM_VERSION";
    public static final int SCHEMA = 1;
    private final ObjectMapper json;
    public ObjectNode parse(String raw) {
        try {
            JsonNode value=json.readTree(raw);
            require(value!=null && value.isObject(),"菲林版本快照格式错误");
            return (ObjectNode)value;
        } catch (com.fasterxml.jackson.core.JsonProcessingException | IllegalArgumentException e) {
            throw new BusinessException(422,"菲林版本快照格式错误");
        }
    }
    /** 内容比较先按文本重解析：JDBC 回值 LongNode 与 JSON 列回读的 IntNode 不能被误判为不同。 */
    public boolean same(ObjectNode saved,ObjectNode fresh) {
        try { return saved.equals(json.readTree(fresh.toString())); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException(422,"菲林版本快照格式错误"); }
    }
    /**
     * 行身份字段：这些不变即视为同一色版内容，发布时不必换版；revision 只是行锁版本，
     * styleNo 现已允许按机种统一改号（历史快照不改），属于显示编号而非内容身份，不参与行级换版判断。
     */
    private static final List<String> STYLE_IDENTITY = List.of("name", "colorNo", "printSide",
            "finish", "mesh", "imageFileId", "inkColor", "printOptions");

    /** 按 styleId 取快照行，供发布逐行比对；非法 styleId 直接忽略。 */
    /**
     * 新草稿/新版本按当前 style 主数据刷新色版号；已发布历史快照本身不改。
     * 返回是否发生变化，供保存/发布决定写回草稿。
     */
    public boolean refreshStyleNos(ObjectNode content, Map<Long, String> currentStyleNos) {
        boolean changed = false;
        JsonNode styles = content.path("styles");
        if (!styles.isArray() || currentStyleNos == null || currentStyleNos.isEmpty()) return false;
        for (JsonNode node : styles) {
            if (!(node instanceof ObjectNode row)) continue;
            long styleId = row.path("styleId").asLong(0);
            String current = currentStyleNos.get(styleId);
            if (styleId <= 0 || current == null || current.isBlank()) continue;
            if (!current.equals(row.path("styleNo").asText(""))) {
                row.put("styleNo", current);
                changed = true;
            }
        }
        return changed;
    }

    public Map<Long, JsonNode> stylesById(ObjectNode content) {
        Map<Long, JsonNode> styles = new LinkedHashMap<>();
        content.path("styles").forEach(row -> {
            long styleId = row.path("styleId").asLong();
            if (styleId > 0) styles.put(styleId, row);
        });
        return styles;
    }

    /** 上一版没有该样式（null）一律视为变化；数字按数值比较，避免 IntNode/LongNode 误判。 */
    public boolean sameStyle(JsonNode previous, JsonNode current) {
        if (previous == null || current == null) return false;
        for (String key : STYLE_IDENTITY) {
            if ("printOptions".equals(key)) {
                String left = previous.path(key).isTextual() ? previous.path(key).asText() : null;
                String right = current.path(key).isTextual() ? current.path(key).asText() : null;
                if (!Objects.equals(FilmPrintOptions.normalize(left), FilmPrintOptions.normalize(right))) return false;
            } else if (!sameValue(previous.path(key), current.path(key))) return false;
        }
        return true;
    }

    private boolean sameValue(JsonNode left, JsonNode right) {
        JsonNode a = blank(left), b = blank(right);
        if (a == null || b == null) return a == b;
        if (a.isNumber() && b.isNumber()) return a.decimalValue().compareTo(b.decimalValue()) == 0;
        return a.equals(b);
    }

    private JsonNode blank(JsonNode value) {
        return value == null || value.isNull() || value.isMissingNode() ? null : value;
    }

    /** 色版行在快照里的基础键；印刷要求以可选扩展字段保存，兼容旧快照。 */
    private static final List<String> STYLE_KEYS = List.of("styleId","styleNo","name","productId","colorNo",
            "printSide","finish","mesh","imageFileId","revision");

    public ObjectNode content(long productId,List<Map<String,Object>> rows,Map<String,Object> film) {
        ObjectNode result=json.createObjectNode().put("schemaVersion",SCHEMA).put("productId",productId);
        if(film!=null) result.set("sourceFilm",json.valueToTree(film));
        var styles=result.putArray("styles");
        for(var source:rows) appendRow(styles,source);
        return result;
    }

    /** 增补色版行（dev-20261208-135）：在已发布内容后追加一行，既有行原样保留。 */
    public ObjectNode appendStyle(ObjectNode base,Map<String,Object> row) {
        ObjectNode result=base.deepCopy();
        appendRow(result.withArray("styles"),row);
        return result;
    }

    public void appendStyleRow(ObjectNode target,Map<String,Object> row) {
        appendRow(target.withArray("styles"),row);
    }

    private void appendRow(com.fasterxml.jackson.databind.node.ArrayNode styles,Map<String,Object> source) {
        var style=styles.addObject();
        for(String key:STYLE_KEYS) style.set(key,json.valueToTree(source.get(key)));
        if (source.get("printOptions") != null) style.set("printOptions", json.valueToTree(source.get("printOptions")));
        style.put("inkColor",Objects.toString(source.get("colorNo"),""));
    }
    /** 草稿保存：按 styleId 就地覆盖行字段。 */
    public void updateStyle(ObjectNode content,long styleId,Map<String,Object> row) {
        for(JsonNode node:content.withArray("styles")) {
            if(node.path("styleId").asLong()!=styleId) continue;
            ObjectNode target=(ObjectNode)node;
            for(String key:STYLE_KEYS) if(row.containsKey(key)) target.set(key,json.valueToTree(row.get(key)));
            if (row.containsKey("printOptions")) target.set("printOptions", json.valueToTree(row.get("printOptions")));
            target.put("inkColor",Objects.toString(row.get("colorNo"),""));
            return;
        }
        require(false,"草稿里没有该色版行");
    }
    /** 草稿作废行：从快照移除，发布时才将 style 置为 VOID。 */
    public boolean removeStyle(ObjectNode content,long styleId) {
        var styles=content.withArray("styles");
        for(int index=0;index<styles.size();index+=1)
            if(styles.get(index).path("styleId").asLong()==styleId) { styles.remove(index); return true; }
        return false;
    }
    /** 草稿表头：名称与设计图只改 sourceFilm 快照，发布时才写 film 表。 */
    public void header(ObjectNode content,String filmName,Long designFileId) {
        ObjectNode source=content.with("sourceFilm");
        if(filmName!=null) source.put("filmName",filmName);
        if(designFileId!=null) source.set("designFileId",json.valueToTree(designFileId));
    }

    public ObjectNode freeze(FilmVersionModels.Master master,FilmVersionModels.Version version,List<Long> requested) {
        ObjectNode content=parse(version.contentSnapshot());
        require(content.path("productId").asLong()==master.productId(),"菲林版本产品身份不一致");
        ObjectNode result=content.deepCopy();
        result.put("model",MODEL).put("masterId",master.masterId()).put("versionId",version.versionId())
                .put("versionNo",version.versionNo());
        Set<Long> remaining=new LinkedHashSet<>(requested);
        require(!remaining.isEmpty() && remaining.size()==requested.size() && remaining.size()<=100,"请选择1至100个不重复样式");
        var selected=result.putArray("styles");
        for(var style:content.path("styles")) if(remaining.remove(style.path("styleId").asLong())) selected.add(style.deepCopy());
        require(remaining.isEmpty(),"所选样式不属于指定菲林版本");
        return validated(master.productId(),version.versionId(),result.toString());
    }
    public ObjectNode validated(long productId,long versionId,String raw) {
        ObjectNode result=parse(raw);
        require(MODEL.equals(result.path("model").asText()) && result.path("schemaVersion").asInt()==SCHEMA
                && result.path("productId").asLong()==productId && productId>0
                && result.path("versionId").asLong()==versionId && versionId>0
                && result.path("masterId").asLong()>0 && result.path("versionNo").asInt()>0,"菲林版本快照身份不一致");
        var styles=result.path("styles");
        require(styles.isArray() && !styles.isEmpty() && styles.size()<=100,"菲林版本快照缺少样式");
        Set<Long> ids=new HashSet<>();
        for(var style:styles) require(style.path("styleId").isIntegralNumber() && style.path("styleId").asLong()>0
                && ids.add(style.path("styleId").asLong()) && !style.path("styleNo").asText().isBlank()
                && style.path("productId").asLong()==productId && style.path("inkColor").isTextual(),"菲林版本快照样式身份错误");
        return result;
    }
    static void require(boolean ok,String message) { if(!ok) throw new BusinessException(422,message); }
}
