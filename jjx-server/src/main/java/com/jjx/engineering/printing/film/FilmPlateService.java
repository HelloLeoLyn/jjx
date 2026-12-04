package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 新模型网版样式/可用片统一判定，候选和齐套共用；实际使用仍由 ScreenService 加锁复核。 */
@Service
@RequiredArgsConstructor
public class FilmPlateService {
    private final FilmEngineeringQuery query;
    private final FilmEngineeringRepository repository;
    private final FilmEngineeringService bindings;
    private final ObjectMapper json;
    private void require(boolean ok,String message) {if(!ok)throw new BusinessException(422,message);}
    public boolean isFilmSource(String raw) {
        var sources=bindings.parse(raw);
        return sources.isArray() && !sources.isEmpty() && "FILM".equals(sources.path(0).path("model").asText());
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public ArrayNode captureSources(String raw) {
        var input=bindings.parse(raw);
        require(input.isArray() && input.size()>0 && input.size()<=100,"请选择1至100张实体底片");
        var result=json.createArrayNode();Set<Long> seen=new HashSet<>();
        List<JsonNode> ordered=new ArrayList<>();input.forEach(ordered::add);ordered.sort(Comparator.comparingLong(item->item.path("copyId").asLong()));
        for(var item:ordered) {
            long copyId=item.path("copyId").asLong();require(copyId>0 && seen.add(copyId),"实体底片ID无效或重复");
            repository.lockCopy(copyId);
            var copies=query.copies(List.of(copyId));require(copies.size()==1,"实体底片不存在");
            var copy=copies.getFirst();require(Set.of("AVAILABLE","REMAINING").contains(copy.get("status")),"实体底片不可用");
            var coverage=new HashSet<>(query.stylesOfCopy(copyId));
            var selected=item.path("styles");require(selected.isArray() && !selected.isEmpty(),"每张底片至少选择一个样式");
            for(var style:selected)require(coverage.contains(style.path("styleId").asLong()),"样式不在该实体底片覆盖范围内");
            var snapshot=bindings.capture(((Number)copy.get("filmId")).longValue(),selected.toString());
            snapshot.put("copyId",copyId);snapshot.put("copyNo",Objects.toString(copy.get("copyNo"),""));
            result.add(snapshot);
        }
        return result;
    }
    @Transactional(readOnly=true)
    public Map<String,Object> copyDetail(long id) {
        var copies=query.copies(List.of(id));require(copies.size()==1,"实体底片不存在");
        var result=new LinkedHashMap<>(copies.getFirst());
        result.put("styleIds",query.stylesOfCopy(id));return result;
    }
    private long number(Object raw) { return raw instanceof Number n?n.longValue():0; }
    @Transactional(readOnly=true)
    public Set<Long> availableCopies(Set<Long> styles) {
        var links=query.copyStyles(styles);Set<Long> copyIds=new LinkedHashSet<>();
        links.forEach(row->copyIds.add(number(row.get("copyId"))));
        Set<Long> available=new HashSet<>();
        for(var copy:query.copies(copyIds))if(Set.of("AVAILABLE","REMAINING").contains(copy.get("status")))available.add(number(copy.get("copyId")));
        Set<Long> covered=new HashSet<>();for(var link:links)if(available.contains(number(link.get("copyId"))))covered.add(number(link.get("styleId")));
        return covered;
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockAvailableCopies(JsonNode snapshot) {
        var needed=styleIds(snapshot);var links=query.copyStyles(needed);
        Set<Long> ids=new TreeSet<>();links.forEach(row->ids.add(number(row.get("copyId"))));
        for(long id:ids)repository.lockCopy(id);
        require(availableCopies(needed).containsAll(needed),"工序样式缺少可用实体底片，不能用版");
    }
    public Set<Long> styleIds(JsonNode snapshot) {
        Set<Long> ids=new LinkedHashSet<>();for(var style:snapshot.path("styles"))ids.add(style.path("styleId").asLong());return ids;
    }
    public Set<Long> sourceStyleIds(String raw) {
        Set<Long> ids=new LinkedHashSet<>();var sources=bindings.parse(raw);
        if(!sources.isArray())return ids;
        for(var source:sources) {
            if(!"FILM".equals(source.path("model").asText()))return Set.of();
            ids.addAll(styleIds(source));
        }
        return ids;
    }
    private boolean parameters(JsonNode requirements,Map<String,Object> plate,Map<String,Object> stretch) {
        if(requirements.has("position") && !requirements.path("position").asText().equals(plate.get("position")))return false;
        for(String prefix:List.of("mesh","tension")) {
            Object actual=stretch.get(prefix.equals("mesh")?"mesh":"tensionNcm");
            if(actual==null)return false;
            var value=new java.math.BigDecimal(actual.toString());
            if(requirements.has(prefix+"Min") && value.compareTo(requirements.path(prefix+"Min").decimalValue())<0)return false;
            if(requirements.has(prefix+"Max") && value.compareTo(requirements.path(prefix+"Max").decimalValue())>0)return false;
        }
        return true;
    }
    /** 工程保存/提交只校验建议版覆盖本工序样式，不在工程阶段判物理可用性。 */
    @Transactional(readOnly=true)
    public void requireCovers(long plateId, JsonNode snapshot) {
        var rows=query.plates(plateId);
        require(rows.size()==1,"建议网版不存在");
        var covered=sourceStyleIds(Objects.toString(rows.getFirst().get("sourcesJson"),null));
        var needed=styleIds(snapshot);
        require(!needed.isEmpty() && covered.containsAll(needed),"建议网版未覆盖该印刷样式");
    }

    /**
     * 工程保存/提交的结构核对：版覆盖样式之外，再核对版位与工序结构、目数与张力是否落在工序要求内。
     * 只看静态参数，不看版此刻能否领用（洗版/框维护由齐套与开工复核）。
     */
    @Transactional(readOnly=true)
    public void requireEngineeringCompatible(long plateId, JsonNode snapshot, JsonNode requirements, String structurePosition) {
        requireCovers(plateId, snapshot);
        var plate = query.plates(plateId).getFirst();
        String requiredPosition = requirements != null && requirements.hasNonNull("position")
                && !requirements.path("position").asText().isBlank()
                ? requirements.path("position").asText().trim()
                : (structurePosition == null ? null : structurePosition.trim());
        String platePosition = Objects.toString(plate.get("position"), "").trim();
        if (requiredPosition != null && !requiredPosition.isBlank() && !platePosition.isBlank())
            require(samePosition(platePosition, requiredPosition),
                    "建议网版版位「" + platePosition + "」与工序结构「" + requiredPosition + "」不一致");
        JsonNode meshMin = requirements == null ? null : requirements.get("meshMin");
        JsonNode meshMax = requirements == null ? null : requirements.get("meshMax");
        JsonNode tensionMin = requirements == null ? null : requirements.get("tensionMin");
        JsonNode tensionMax = requirements == null ? null : requirements.get("tensionMax");
        boolean needMesh = meshMin != null || meshMax != null;
        boolean needTension = tensionMin != null || tensionMax != null;
        if (!needMesh && !needTension) return;
        long stretchId = number(plate.get("stretchId"));
        var stretch = stretchId <= 0 ? null : query.stretches(List.of(stretchId)).stream().findFirst().orElse(null);
        require(stretch != null, "建议网版缺少绷网记录，无法核对目数/张力");
        if (needMesh) requireWithin("目数", decimal(stretch.get("mesh")), meshMin, meshMax);
        if (needTension) requireWithin("张力", decimal(stretch.get("tensionNcm")), tensionMin, tensionMax);
    }

    private boolean samePosition(String platePosition, String requiredPosition) {
        return platePosition.equals(requiredPosition) || platePosition.contains(requiredPosition)
                || requiredPosition.contains(platePosition);
    }

    private java.math.BigDecimal decimal(Object value) {
        if (value == null) return null;
        try {
            return new java.math.BigDecimal(value.toString());
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private void requireWithin(String label, java.math.BigDecimal actual, JsonNode minNode, JsonNode maxNode) {
        if (actual == null) {
            require(false, "建议网版缺少" + label + "记录，无法核对工序要求");
            return;
        }
        if (minNode != null && minNode.isNumber())
            require(actual.compareTo(minNode.decimalValue()) >= 0, "建议网版" + label + "「" + actual.toPlainString() + "」低于工序要求");
        if (maxNode != null && maxNode.isNumber())
            require(actual.compareTo(maxNode.decimalValue()) <= 0, "建议网版" + label + "「" + actual.toPlainString() + "」高于工序要求");
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> candidates(JsonNode snapshot,JsonNode requirements) {
        return evaluator().apply(snapshot,requirements);
    }
    /** 一次核验批量读取候选和物理参数，各工序内存过滤，避免逐样式回查。 */
    @Transactional(readOnly=true)
    public java.util.function.BiFunction<JsonNode,JsonNode,List<Map<String,Object>>> evaluator() {
        var plates=query.plates(null);Set<Long> frameIds=new LinkedHashSet<>(),stretchIds=new LinkedHashSet<>();
        plates.forEach(p->{frameIds.add(number(p.get("frameId")));stretchIds.add(number(p.get("stretchId")));});
        Map<Long,Map<String,Object>> frames=new HashMap<>(),stretches=new HashMap<>();
        query.frames(frameIds).forEach(f->frames.put(number(f.get("frameId")),f));
        query.stretches(stretchIds).forEach(s->stretches.put(number(s.get("stretchId")),s));
        List<Map<String,Object>> eligible=new ArrayList<>();
        for(var plate:plates) {
            var frame=frames.get(number(plate.get("frameId")));var stretch=stretches.get(number(plate.get("stretchId")));
            if(frame==null || stretch==null || !"READY".equals(frame.get("status")) || !"0".equals(Objects.toString(frame.get("delFlag"),"0")))continue;
            if(stretch.get("endTime")!=null || !(Boolean.TRUE.equals(stretch.get("qualified")) || Integer.valueOf(1).equals(stretch.get("qualified"))))continue;
            var candidate=new LinkedHashMap<>(plate);candidate.put("frameNo",frame.get("frameNo"));candidate.put("mesh",stretch.get("mesh"));
            candidate.put("tensionNcm",stretch.get("tensionNcm"));candidate.put("availability",true);eligible.add(candidate);
        }
        return (snapshot,requirements)-> {
            Set<Long> needed=styleIds(snapshot);if(needed.isEmpty())return List.of();
            return eligible.stream().filter(plate->sourceStyleIds(Objects.toString(plate.get("sourcesJson"),null)).containsAll(needed)
                && parameters(requirements,plate,plate)).map(plate->(Map<String,Object>)new LinkedHashMap<String,Object>(plate)).toList();
        };
    }
}
