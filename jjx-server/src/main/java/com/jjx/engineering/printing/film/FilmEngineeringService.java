package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 档案+样式绑定唯一真源：保存时由服务端拍内容快照，打印/生产只消费冻结快照。 */
@Service
@RequiredArgsConstructor
public class FilmEngineeringService {
    private final FilmQuery query;
    private final FilmEngineeringRepository repository;
    private final ObjectMapper json;

    private void require(boolean ok,String message) { if (!ok) throw new BusinessException(422,message); }
    public JsonNode parse(String raw) {
        try { return raw==null || raw.isBlank() ? json.nullNode() : json.readTree(raw); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException(422,"菲林样式快照格式异常"); }
    }

    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public ObjectNode capture(long filmId,String selectedJson) {
        require(filmId>0,"菲林档案ID无效");
        var descendants=query.selfAndDescendants(filmId);
        repository.lock(filmId,descendants);
        var film=query.film(filmId);
        require(film!=null && !"DISABLED".equals(film.get("status")),"菲林档案不存在或已停用");
        var ids=query.styleIdsOfFilms(descendants);
        repository.lockStyles(ids);
        repository.lockAssociations(descendants);
        Map<Long,Map<String,Object>> available=new LinkedHashMap<>();
        for (var style:query.stylesOfFilms(descendants)) available.put(((Number)style.get("styleId")).longValue(),style);
        JsonNode selected=parse(selectedJson);
        if (selected.isObject()) {
            require(!selected.hasNonNull("filmId") || selected.path("filmId").asLong()==filmId,"样式快照不属于当前菲林档案");
            selected=selected.path("styles");
        }
        if (selected.isNull()) {
            ArrayNode all=json.createArrayNode();
            available.keySet().forEach(id->all.addObject().put("styleId",id));
            selected=all;
        }
        require(selected.isArray() && selected.size()>0 && selected.size()<=100,"请选择1至100个档案样式");
        ObjectNode snapshot=json.createObjectNode();
        snapshot.put("model","FILM");snapshot.put("filmId",filmId);
        snapshot.put("filmNo",Objects.toString(film.get("filmNo"),""));
        snapshot.put("filmName",Objects.toString(film.get("name"),""));
        snapshot.set("designFileId",json.valueToTree(film.get("designFileId")));
        snapshot.set("revision",json.valueToTree(film.get("revision")));
        ArrayNode frozen=snapshot.putArray("styles");
        Set<Long> seen=new HashSet<>();
        for (var item:selected) {
            long id=item.path("styleId").asLong();
            require(item.path("styleId").isIntegralNumber() && seen.add(id) && available.containsKey(id),"样式不存在、重复或不在当前档案覆盖范围内");
            var source=available.get(id);
            require(FilmEngineeringQuery.bindable(Objects.toString(source.get("status"),"")),"停用或作废样式不能用于新的工程绑定："+id);
            ObjectNode style=frozen.addObject();
            for (String key:List.of("styleId","styleNo","name","colorNo","printSide","printOptions","finish","mesh"))
                style.set(key,json.valueToTree(source.get(key)));
            // 显式空覆盖有效；不把旧油墨物料/罐号作为样式身份再次写入。
            if (item.has("inkColor")) {
                require(item.path("inkColor").isTextual() && item.path("inkColor").asText().length()<=100,"样式色号须为100字以内文本");
                style.put("inkColor",item.path("inkColor").asText());
            } else style.put("inkColor",Objects.toString(source.get("colorNo"),""));
        }
        return snapshot;
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public ObjectNode capture(long filmId,String selectedJson,String requirements) {
        var snapshot=capture(filmId,selectedJson);
        var supplied=parse(requirements).path("styles");
        if(supplied.isArray()) {
            Set<Long> selected=new HashSet<>();snapshot.path("styles").forEach(style->selected.add(style.path("styleId").asLong()));
            for(var override:supplied) {
                long id=override.path("styleId").asLong();require(selected.contains(id),"工序色号覆盖不属于所选菲林样式");
                if(!override.has("inkColor"))continue;
                require(override.path("inkColor").isTextual() && override.path("inkColor").asText().length()<=100,"样式色号须为100字以内文本");
                for(var style:snapshot.path("styles"))if(style.path("styleId").asLong()==id)((ObjectNode)style).set("inkColor",override.get("inkColor"));
            }
        }
        return snapshot;
    }

    /** 严格读取已存快照；不回查当前样式去补历史，也不接受新旧身份混合。 */
    public ObjectNode frozen(long filmId,String raw) {
        JsonNode snapshot=parse(raw);
        require(snapshot.isObject() && "FILM".equals(snapshot.path("model").asText())
                && snapshot.path("filmId").asLong()==filmId && filmId>0,"菲林档案快照缺失或身份不一致");
        var styles=snapshot.path("styles");
        require(styles.isArray() && !styles.isEmpty() && styles.size()<=100,"菲林快照未记录样式");
        Set<Long> ids=new HashSet<>();Set<String> nos=new HashSet<>();
        for (var style:styles) {
            require(style.path("styleId").isIntegralNumber() && style.path("styleId").asLong()>0
                    && ids.add(style.path("styleId").asLong()) && style.path("styleNo").isTextual()
                    && !style.path("styleNo").asText().isBlank() && nos.add(style.path("styleNo").asText())
                    && style.path("inkColor").isTextual(),"菲林快照样式身份/色号缺失或重复");
        }
        return ((ObjectNode)snapshot).deepCopy();
    }

    /** 印刷要求里的样式引用由已捕获快照统一生成，保留目数/张力等独立要求。 */
    public String requirements(ObjectNode snapshot,String raw) {
        var parsed=parse(raw);
        require(parsed.isNull() || parsed.isObject(),"印刷要求须为对象");
        ObjectNode value=parsed.isObject() ? ((ObjectNode)parsed).deepCopy() : json.createObjectNode();
        ArrayNode styles=value.putArray("styles");
        for (var item:snapshot.path("styles")) {
            ObjectNode style=styles.addObject();
            for (String key:List.of("styleId","styleNo","inkColor")) style.set(key,item.path(key).deepCopy());
        }
        return value.toString();
    }
}
