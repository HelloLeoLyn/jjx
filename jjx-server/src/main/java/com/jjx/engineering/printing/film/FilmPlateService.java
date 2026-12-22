package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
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
    @Autowired(required = false)
    private FilmStyleCoPlateQuery coPlateQuery;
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
            var copy=query.copySnapshot(copyId);require(copy!=null,"实体底片不存在");
            // 晒版只吃已回片登记的实物片（dev-20261209-013）：待出片/待回片一律按真实状态拦截。
            String copyStatus=Objects.toString(copy.get("status"),"");
            require(Set.of("AVAILABLE","REMAINING").contains(copyStatus),
                    "实体底片 " + Objects.toString(copy.get("copyNo"),"") + " 尚未回片（"
                            + copyStatusLabel(copyStatus) + "），不能用于晒版");
            var coverage=new HashSet<>(query.stylesOfCopy(copyId));
            var selected=item.path("styles");require(selected.isArray() && !selected.isEmpty(),"每张底片至少选择一个样式");
            Set<Long> styleIds=new LinkedHashSet<>();
            for(var style:selected) {
                long styleId=style.path("styleId").asLong();
                require(coverage.contains(styleId),"样式不在该实体底片覆盖范围内");
                require(styleIds.add(styleId),"样式不能重复选择");
            }
            var source=sourceOf(copy,styleIds);
            source.put("copyId",copyId);source.put("copyNo",Objects.toString(copy.get("copyNo"),""));
            result.add(source);
        }
        return result;
    }

    /** 来源取实体片申请时冻结的快照：版本片写版本身份，拼版片写拼版身份，历史 FILM 片保留历史样式。 */
    private ObjectNode sourceOf(Map<String,Object> copy,Set<Long> styleIds) {
        JsonNode frozen=bindings.parse(Objects.toString(copy.get("contentSnapshot"),null));
        ObjectNode source;
        if(copy.get("impositionId")!=null)
            source=impositionSource(copy,frozen,styleIds);
        else if(frozen!=null && frozen.isObject() && FilmMultiIssueService.MODEL.equals(frozen.path("model").asText()))
            source=multiIssueSource(copy,frozen,styleIds);
        else if(frozen!=null && frozen.isObject() && FilmVersionSnapshot.MODEL.equals(frozen.path("model").asText()))
            source=versionSource(copy,frozen,styleIds);
        else if(frozen!=null && frozen.isObject())
            source=legacySource(copy,frozen,styleIds);
        else
            source=fallbackSource(copy,styleIds);
        return source;
    }

    /**
     * 拼版片来源（dev-20261208-160）：一张片覆盖多个产品的色版行，film_id 为空，
     * 版本身份在 styles[] 每行上；公共字段只在全部所选行一致时写入，混排留空。
     * model 仍是 FILM（网版/晒版下游按 FILM 解释来源），额外带 impositionId / impositionNo。
     */
    private ObjectNode impositionSource(Map<String,Object> copy,JsonNode frozen,Set<Long> styleIds) {
        require(frozen!=null && frozen.isObject()
                && FilmImpositionService.MODEL.equals(frozen.path("model").asText()),"拼版片来源快照缺失");
        ObjectNode out=json.createObjectNode();
        out.put("model","FILM").put("sourceModel",FilmImpositionService.MODEL);
        out.put("impositionId",frozen.path("impositionId").asLong());
        out.put("impositionNo",frozen.path("impositionNo").asText(""));
        out.put("impositionName",frozen.path("impositionName").asText(""));
        ArrayNode styles=out.putArray("styles");
        Set<Long> products=new LinkedHashSet<>(),versions=new LinkedHashSet<>(),designs=new LinkedHashSet<>();
        for(var line:frozen.path("lines")) {
            long styleId=line.path("styleId").asLong();
            if(!styleIds.contains(styleId)) continue;
            styles.add(line.deepCopy());
            products.add(line.path("productId").asLong());
            versions.add(line.path("filmVersionId").asLong());
            designs.add(line.path("designFileId").asLong());
        }
        require(styles.size()==styleIds.size(),"拼版快照缺少所选样式");
        if(products.size()==1) out.put("productId",products.iterator().next());
        if(versions.size()==1) {
            out.put("filmVersionId",versions.iterator().next());
            long versionId=versions.iterator().next();
            for(var line:frozen.path("lines"))
                if(line.path("filmVersionId").asLong()==versionId) { out.put("filmVersionNo",line.path("versionNo").asInt()); break; }
        }
        // 实物拆片子片有自己的裁剪/上传图时优先用它；无子片图才回退到各行一致的来源设计图。
        if(copy.get("designFileId")!=null) out.set("designFileId",json.valueToTree(copy.get("designFileId")));
        else if(designs.size()==1 && designs.iterator().next()>0) out.put("designFileId",designs.iterator().next());
        return out;
    }

    /** 底片出片单一流程（dev-20261208-165）：多产品片 film_id 可空，版本身份在每行上。 */
    private ObjectNode multiIssueSource(Map<String,Object> copy,JsonNode frozen,Set<Long> styleIds) {
        ObjectNode out=json.createObjectNode();
        out.put("model","FILM").put("sourceModel",FilmMultiIssueService.MODEL);
        if(copy.get("filmId")!=null) {
            var film=query.film(((Number)copy.get("filmId")).longValue());
            if(film!=null) {
                out.put("filmId",((Number)copy.get("filmId")).longValue());
                out.put("filmNo",Objects.toString(film.get("filmNo"),""));
                out.put("filmName",Objects.toString(film.get("filmName"),""));
            }
        }
        if(frozen.path("productId").isNumber()) out.put("productId",frozen.path("productId").asLong());
        if(copy.get("designFileId")!=null) out.set("designFileId",json.valueToTree(copy.get("designFileId")));
        else out.set("designFileId",json.nullNode());
        ArrayNode styles=out.putArray("styles");
        Set<Long> versions=new LinkedHashSet<>(),products=new LinkedHashSet<>();
        for(var style:frozen.path("styles")) {
            long styleId=style.path("styleId").asLong();
            if(!styleIds.contains(styleId)) continue;
            styles.add(style.deepCopy());
            versions.add(style.path("filmVersionId").asLong());
            products.add(style.path("productId").asLong());
        }
        require(styles.size()==styleIds.size(),"出片快照缺少所选样式");
        if(versions.size()==1) {
            long versionId=versions.iterator().next();
            out.put("filmVersionId",versionId);
            for(var style:frozen.path("styles"))
                if(style.path("filmVersionId").asLong()==versionId) { out.put("filmVersionNo",style.path("versionNo").asInt()); break; }
        }
        if(products.size()==1) out.put("productId",products.iterator().next());
        return out;
    }

    private ObjectNode versionSource(Map<String,Object> copy,JsonNode frozen,Set<Long> styleIds) {
        long filmId=((Number)copy.get("filmId")).longValue();
        long versionId=frozen.path("versionId").asLong(),masterId=frozen.path("masterId").asLong();
        int versionNo=frozen.path("versionNo").asInt();
        require(versionId>0 && versionNo>0 && masterId>0,"实体底片版本身份缺失");
        var film=query.film(filmId);require(film!=null,"实体底片所属档案不存在");
        ObjectNode out=json.createObjectNode();
        out.put("model","FILM").put("sourceModel","FILM_VERSION");
        out.put("filmId",filmId);
        out.put("filmNo",Objects.toString(film.get("filmNo"),""));
        out.put("filmName",Objects.toString(film.get("filmName"),""));
        out.set("designFileId",copy.get("designFileId")!=null
                ? json.valueToTree(copy.get("designFileId")) : designOf(frozen,film));
        out.put("filmVersionId",versionId).put("filmVersionNo",versionNo).put("masterId",masterId);
        out.put("productId",frozen.path("productId").asLong());
        ArrayNode styles=out.putArray("styles");
        for(var style:frozen.path("styles")) if(styleIds.contains(style.path("styleId").asLong())) styles.add(style.deepCopy());
        require(styles.size()==styleIds.size(),"版本快照缺少所选样式");
        // 下游统一按 FILM 来源解释；这里只增加版本身份，不改样式身份。
        bindings.frozen(filmId,out.toString());
        return out;
    }

    private ObjectNode legacySource(Map<String,Object> copy,JsonNode frozen,Set<Long> styleIds) {
        long filmId=((Number)copy.get("filmId")).longValue();
        ObjectNode out=json.createObjectNode();
        out.put("model","FILM").put("sourceModel","FILM");
        out.put("filmId",filmId);
        out.put("filmNo",frozen.path("filmNo").asText(""));
        out.put("filmName",frozen.path("filmName").asText(""));
        out.set("designFileId",copy.get("designFileId")!=null
                ? json.valueToTree(copy.get("designFileId")) : designOf(frozen,query.film(filmId)));
        out.set("revision",frozen.path("revision").deepCopy());
        ArrayNode styles=out.putArray("styles");
        for(var style:frozen.path("styles")) {
            long styleId=style.path("styleId").asLong();
            if(!styleIds.contains(styleId)) continue;
            ObjectNode row=style.deepCopy();
            if(!row.hasNonNull("inkColor")) row.put("inkColor",Objects.toString(row.path("colorNo").asText(""),""));
            require(!row.path("styleNo").asText().isBlank() && row.path("inkColor").isTextual(),"历史快照样式身份缺失");
            styles.add(row);
        }
        require(styles.size()==styleIds.size(),"历史快照缺少所选样式");
        bindings.frozen(filmId,out.toString());
        return out;
    }

    private ObjectNode fallbackSource(Map<String,Object> copy,Set<Long> styleIds) {
        long filmId=((Number)copy.get("filmId")).longValue();
        String selected=styleIds.stream().sorted().map(id->"{\"styleId\":"+id+"}")
                .collect(java.util.stream.Collectors.joining(",","[","]"));
        ObjectNode out=bindings.capture(filmId,selected);
        out.put("sourceModel","LEGACY_CAPTURE");
        return out;
    }

    private JsonNode designOf(JsonNode frozen,Map<String,Object> film) {
        var design=frozen.path("sourceFilm").path("designFileId");
        if(design.isNumber() && design.asLong()>0) return design;
        var top=frozen.path("designFileId");
        if(top.isNumber() && top.asLong()>0) return top;
        return json.valueToTree(film==null?null:film.get("designFileId"));
    }

    @Transactional(readOnly=true)
    public Map<String,Object> copyDetail(long id) {
        var copy=query.copySnapshot(id);require(copy!=null,"实体底片不存在");
        JsonNode frozenSnapshot=bindings.parse(Objects.toString(copy.get("contentSnapshot"),null));
        if(copy.get("impositionId")!=null) return withLocation(impositionDetail(copy,frozenSnapshot),copy);
        if(frozenSnapshot!=null && frozenSnapshot.isObject()
                && FilmMultiIssueService.MODEL.equals(frozenSnapshot.path("model").asText()))
            return withLocation(multiIssueDetail(copy,frozenSnapshot),copy);
        long filmId=((Number)copy.get("filmId")).longValue();
        var film=query.film(filmId);
        var coverage=new LinkedHashSet<>(query.stylesOfCopy(id));
        JsonNode frozen=frozenSnapshot;
        List<Map<String,Object>> styles=new ArrayList<>();
        Long versionId=null;Integer versionNo=null;
        if(frozen!=null && frozen.isObject() && FilmVersionSnapshot.MODEL.equals(frozen.path("model").asText())) {
            versionId=frozen.path("versionId").asLong();versionNo=frozen.path("versionNo").asInt();
            for(var style:frozen.path("styles")) if(coverage.contains(style.path("styleId").asLong())) styles.add(styleRow(style));
        } else if(frozen!=null && frozen.isObject()) {
            for(var style:frozen.path("styles")) {
                if(!coverage.contains(style.path("styleId").asLong())) continue;
                ObjectNode row=style.deepCopy();
                if(!row.hasNonNull("inkColor")) row.put("inkColor",Objects.toString(row.path("colorNo").asText(""),""));
                styles.add(styleRow(row));
            }
        } else {
            // 历史片缺少快照：按当前档案样式展示；前端另标记历史缺失，不伪造历史来源。
            for(var style:query.styles(query.styleIdsOfFilm(filmId)))
                if(coverage.contains(((Number)style.get("styleId")).longValue())) styles.add(style);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("copyId",copy.get("copyId"));
        result.put("copyNo",copy.get("copyNo"));
        result.put("filmId",filmId);
        result.put("status",copy.get("status"));
        result.put("revision",copy.get("revision"));
        result.put("sourceType","FILM");
        result.put("designFileId",copy.get("designFileId"));
        result.put("filmVersionId",versionId);
        result.put("filmVersionNo",versionNo);
        result.put("versionSource",versionId!=null?"FILM_VERSION":"FILM");
        result.put("film",film);
        result.put("designSource",designSource(copy));
        result.put("styles",styles);
        return withLocation(result,copy);
    }

    /** 实体片详情回显位置：标准库位编码/名称 + 小格号；location 保留历史旧文本（dev-20261216-031）。 */
    private Map<String,Object> withLocation(Map<String,Object> result,Map<String,Object> copy) {
        result.put("location",copy.get("location"));
        result.put("locationId",copy.get("locationId"));
        result.put("slotNo",copy.get("slotNo"));
        if(copy.get("locationId") instanceof Number id) {
            var location=query.location(id.longValue());
            if(location!=null) {
                result.put("locationCode",location.get("locationCode"));
                result.put("locationName",location.get("locationName"));
            }
        }
        return result;
    }

    /**
     * 拼版片详情（dev-20261208-160）：film 为空，来源是拼版号 + 各行自己的版本；
     * 覆盖色版只列本片实际覆盖（可在拼版后被拆/改，历史片仍以快照为准）。
     */
    private Map<String,Object> impositionDetail(Map<String,Object> copy,JsonNode frozen) {
        require(frozen!=null && frozen.isObject()
                && FilmImpositionService.MODEL.equals(frozen.path("model").asText()),"拼版片来源快照缺失");
        long copyId=((Number)copy.get("copyId")).longValue();
        var coverage=new LinkedHashSet<>(query.stylesOfCopy(copyId));
        List<Map<String,Object>> styles=new ArrayList<>();
        Set<Long> products=new LinkedHashSet<>();
        for(var line:frozen.path("lines")) {
            long styleId=line.path("styleId").asLong();
            if(!coverage.contains(styleId)) continue;
            styles.add(styleRow(line));
            products.add(line.path("productId").asLong());
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("copyId",copy.get("copyId"));
        result.put("copyNo",copy.get("copyNo"));
        result.put("filmId",null);
        result.put("status",copy.get("status"));
        result.put("revision",copy.get("revision"));
        result.put("sourceType","IMPOSITION");
        result.put("designFileId",copy.get("designFileId"));
        result.put("filmVersionId",null);
        result.put("filmVersionNo",null);
        result.put("versionSource",FilmImpositionService.MODEL);
        result.put("impositionId",frozen.path("impositionId").asLong());
        result.put("impositionNo",frozen.path("impositionNo").asText(""));
        result.put("impositionName",frozen.path("impositionName").asText(""));
        result.put("productCount",products.size());
        result.put("film",null);
        result.put("styles",styles);
        return result;
    }

    /** 底片出片单一流程详情（dev-20261208-165）：film_id 可空，图来源与逐行版本来自快照。 */
    private Map<String,Object> multiIssueDetail(Map<String,Object> copy,JsonNode frozen) {
        long copyId=((Number)copy.get("copyId")).longValue();
        var coverage=new LinkedHashSet<>(query.stylesOfCopy(copyId));
        List<Map<String,Object>> styles=new ArrayList<>();
        Set<Long> versions=new LinkedHashSet<>();
        for(var style:frozen.path("styles")) {
            if(!coverage.contains(style.path("styleId").asLong())) continue;
            styles.add(styleRow(style));
            versions.add(style.path("filmVersionId").asLong());
        }
        Long filmId=copy.get("filmId") instanceof Number n?n.longValue():null;
        var result=new LinkedHashMap<String,Object>();
        result.put("copyId",copy.get("copyId"));
        result.put("copyNo",copy.get("copyNo"));
        result.put("filmId",filmId);
        result.put("status",copy.get("status"));
        result.put("revision",copy.get("revision"));
        result.put("sourceType",FilmMultiIssueService.MODEL);
        result.put("designFileId",copy.get("designFileId"));
        result.put("designSource",designSource(copy));
        if(versions.size()==1) {
            long versionId=versions.iterator().next();
            result.put("filmVersionId",versionId);
            for(var style:frozen.path("styles"))
                if(style.path("filmVersionId").asLong()==versionId) { result.put("filmVersionNo",style.path("versionNo").asInt()); break; }
        } else {
            result.put("filmVersionId",null);
            result.put("filmVersionNo",null);
        }
        result.put("versionSource",FilmMultiIssueService.MODEL);
        result.put("film",filmId==null?null:query.film(filmId));
        result.put("styles",styles);
        return result;
    }

    private JsonNode designSource(Map<String,Object> copy) {
        JsonNode raw=bindings.parse(Objects.toString(copy.get("designSourceJson"),null));
        return raw==null?json.nullNode():raw;
    }

    private Map<String,Object> styleRow(JsonNode style) {
        return json.convertValue(style,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});
    }

    private long number(Object raw) { return raw instanceof Number n?n.longValue():0; }
    private static String copyStatusLabel(String status) {
        return switch (Objects.toString(status,"")) {
            case "REQUESTED" -> "待出片";
            case "ISSUED" -> "待回片";
            case "CANCELLED" -> "已取消";
            case "DESTROYED" -> "报废";
            case "ARCHIVED" -> "已封存";
            default -> "当前状态 " + status;
        };
    }
    @Transactional(readOnly=true)
    public Set<Long> availableCopies(Set<Long> styles) {
        var links=query.copyStyles(styles);Set<Long> copyIds=new LinkedHashSet<>();
        links.forEach(row->copyIds.add(number(row.get("copyId"))));
        Set<Long> available=new HashSet<>();
        for(var copy:query.copies(copyIds))if(Set.of("AVAILABLE","REMAINING").contains(copy.get("status")))available.add(number(copy.get("copyId")));
        Set<Long> covered=new HashSet<>();for(var link:links)if(available.contains(number(link.get("copyId"))))covered.add(number(link.get("styleId")));
        return expandStyles(covered);
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockAvailableCopies(JsonNode snapshot) {
        var needed=styleIds(snapshot);var links=query.copyStyles(needed);
        Set<Long> ids=new TreeSet<>();links.forEach(row->ids.add(number(row.get("copyId"))));
        for(long id:ids)repository.lockCopy(id);
        if(!availableCopies(needed).containsAll(needed)) {
            // 齐套/用版只认可用底片（dev-20261209-013）：待出片/待回片必须给出明确原因。
            long pending=query.copies(ids).stream().filter(copy->{
                String status=Objects.toString(copy.get("status"),"");
                return "REQUESTED".equals(status) || "ISSUED".equals(status);
            }).count();
            require(false,pending>0
                    ? "存在未回片底片（待出片/待回片 "+pending+" 张），齐套/用版必须有已回片的可用底片"
                    : "工序样式缺少可用实体底片，不能用版");
        }
    }
    public Set<Long> styleIds(JsonNode snapshot) {
        Set<Long> ids=new LinkedHashSet<>();for(var style:snapshot.path("styles"))ids.add(style.path("styleId").asLong());return expandStyles(ids);
    }
    /** 共版组内样式视为同一可用资源集合；无共版时原样返回。 */
    private Set<Long> expandStyles(Set<Long> ids) {
        if(coPlateQuery==null||ids.isEmpty())return ids;
        Set<Long> expanded=coPlateQuery.expand(ids);
        return expanded.isEmpty()?ids:expanded;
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
     * 工程保存/提交的结构核对：版覆盖样式，目数与张力落在工序要求内；位置不比较（任务码 dev-20261205-001）。
     * 网版登记的是「印刷位置」自由文本（制版默认「居中」，历史值为 MAIN 等），不是面板/上线/下线版位，
     * 拿它比工序结构会误拦保存；位置仍由齐套与开工按印刷要求核对。
     * 只看静态参数，不看版此刻能否领用（洗版/框维护由齐套与开工复核）。
     */
    @Transactional(readOnly=true)
    public void requireEngineeringCompatible(long plateId, JsonNode snapshot, JsonNode requirements) {
        requireCovers(plateId, snapshot);
        var plate = query.plates(plateId).getFirst();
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
            var candidate=new LinkedHashMap<>(plate);candidate.put("frameNo",frame.get("frameNo"));candidate.put("frameLocation",frame.get("location"));candidate.put("mesh",stretch.get("mesh"));
            candidate.put("tensionNcm",stretch.get("tensionNcm"));candidate.put("availability",true);eligible.add(candidate);
        }
        return (snapshot,requirements)-> {
            Set<Long> needed=styleIds(snapshot);if(needed.isEmpty())return List.of();
            return eligible.stream().filter(plate->sourceStyleIds(Objects.toString(plate.get("sourcesJson"),null)).containsAll(needed)
                && parameters(requirements,plate,plate)).map(plate->(Map<String,Object>)new LinkedHashMap<String,Object>(plate)).toList();
        };
    }
}
