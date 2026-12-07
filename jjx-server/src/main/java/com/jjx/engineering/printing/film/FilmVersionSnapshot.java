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
    public ObjectNode content(long productId,List<Map<String,Object>> rows,Map<String,Object> film) {
        ObjectNode result=json.createObjectNode().put("schemaVersion",SCHEMA).put("productId",productId);
        if(film!=null) result.set("sourceFilm",json.valueToTree(film));
        var styles=result.putArray("styles");
        for(var source:rows) {
            var style=styles.addObject();
            for(String key:List.of("styleId","styleNo","name","productId","colorNo","printSide","finish","mesh","imageFileId","revision"))
                style.set(key,json.valueToTree(source.get(key)));
            style.put("inkColor",Objects.toString(source.get("colorNo"),""));
        }
        return result;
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
