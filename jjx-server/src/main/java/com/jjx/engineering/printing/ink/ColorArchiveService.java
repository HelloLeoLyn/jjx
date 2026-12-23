package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.dto.SysDictItemDTO;
import com.jjx.system.service.SysDictService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 新增/编辑/停用仍走公共字典服务及其缓存失效机制。标识不改名，不删除历史。 */
@Service
@RequiredArgsConstructor
public class ColorArchiveService {
    private final ColorArchiveRepository repository;
    private final SysDictService dictionaries;
    private final ObjectMapper json;
    public record Input(String code,String label,String group,List<String> groups,String hex,String book,String source) {
        public Input(String code,String label,String group,String hex){this(code,label,group,null,hex,null,null);}
        public Input(String code,String label,String group,String hex,String book,String source){this(code,label,group,null,hex,book,source);}
    }
    public Map<String,Object> list(String keyword,Boolean active,int page,int size) {
        return list(keyword,active,null,page,size);
    }
    private static final List<String> STANDARD_GROUPS = List.of("黄","橙","红","粉","紫","蓝","绿","棕","灰","黑","白","金属","荧光");

    public Map<String,Object> list(String keyword,Boolean active,String book,int page,int size) {
        return list(keyword,active,book,null,false,page,size);
    }
    /** 色组为持久化字典属性（ext_data.groups 数组）；任意所选色组命中，精确筛选在分页之前。 */
    public Map<String,Object> list(String keyword,Boolean active,String book,List<String> groups,Boolean ungrouped,int page,int size) {
        String kw=Objects.toString(keyword,"").trim().toUpperCase(Locale.ROOT);
        String bookFilter=Objects.toString(book,"").trim();
        List<String> filters=filterGroups(groups);
        if(Boolean.TRUE.equals(ungrouped) && !filters.isEmpty()) throw new BusinessException("未分组与指定色组不能同时筛选");
        var all=repository.items().stream().map(this::view).toList();
        var options=new LinkedHashSet<>(STANDARD_GROUPS);
        all.stream().flatMap(row->rowGroups(row).stream()).sorted().forEach(options::add);
        var rows=all.stream()
                .filter(row->active==null || active.equals(row.get("active")))
                .filter(row->bookFilter.isBlank() || Objects.toString(row.get("book"),"").equalsIgnoreCase(bookFilter))
                .filter(row->filters.isEmpty() || rowGroups(row).stream().anyMatch(group->filters.stream().anyMatch(filter->group.equalsIgnoreCase(filter))))
                .filter(row->!Boolean.TRUE.equals(ungrouped) || rowGroups(row).isEmpty())
                .filter(row->kw.isBlank() || matchesKeyword(row, kw)).toList();
        int limit=Math.max(1,Math.min(size,100)),offset=(Math.max(1,Math.min(page,100000))-1)*limit;
        return Map.of("records",rows.subList(Math.min(offset,rows.size()),Math.min(offset+limit,rows.size())),
                "total",rows.size(),"groups",new ArrayList<>(options));
    }
    /** 常见色系名称统一保存；非标准名称仍原样保留，允许客户自定义分组。 */
    private static String normalizeGroup(String raw) {
        String value=text(raw,500,"");
        String base=value.replaceFirst("(?:色组|色系|色|系|组)$", "");
        return STANDARD_GROUPS.contains(base)?base:value;
    }
    /** 色组多选：去空、去重、保持顺序，逐项沿用单选时的标准名归一。 */
    private static List<String> normalizeGroups(List<String> raw) {
        List<String> result=new ArrayList<>();
        if(raw==null)return result;
        Set<String> seen=new HashSet<>();
        for(String value:raw) {
            String group=normalizeGroup(value);
            if(!group.isEmpty() && seen.add(group.toLowerCase(Locale.ROOT))) result.add(group);
        }
        return result;
    }
    private static List<String> filterGroups(List<String> raw) {
        if(raw==null)return List.of();
        List<String> result=new ArrayList<>();
        for(String value:raw) {
            String group=Objects.toString(value,"").trim();
            if(!group.isEmpty() && !result.contains(group)) result.add(group);
        }
        return result;
    }
    @SuppressWarnings("unchecked")
    private static List<String> rowGroups(Map<String,Object> row) {
        Object value=row.get("groups");
        return value instanceof List<?> ? (List<String>)value : List.of();
    }
    private static boolean matchesKeyword(Map<String,Object> row,String kw) {
        for(String key:List.of("code","label","hex","book","source"))
            if(Objects.toString(row.get(key),"").toUpperCase(Locale.ROOT).contains(kw)) return true;
        return rowGroups(row).stream().anyMatch(group->group.toUpperCase(Locale.ROOT).contains(kw));
    }
    @Transactional(rollbackFor=Exception.class)
    public void save(Long id,Input input) {
        if(input==null)throw new BusinessException("缺少色号资料");
        String code=codeText(input.code());
        if(code.isEmpty() || code.length()>50)throw new BusinessException("色号须为1至50字");
        String identity=ColorCode.normalize(code);
        String hex=Objects.toString(input.hex(),"").trim().toUpperCase(Locale.ROOT);
        if(!hex.isBlank() && !hex.matches("#[0-9A-F]{6}"))throw new BusinessException("屏幕色值须为#RRGGBB");
        List<String> groups=normalizeGroups(input.groups()!=null?input.groups():(input.group()==null?List.of():List.of(input.group())));
        repository.lock();var rows=repository.items();
        Map<String,Object> old=id==null?null:find(rows,id);
        if(old!=null && !ColorCode.normalize(old.get("code").toString()).equals(identity))
            throw new BusinessException("色号标识不可改名，请新增色号并停用旧档案");
        if(rows.stream().anyMatch(row->!Objects.equals(row.get("id"),id) && ColorCode.normalize(row.get("code").toString()).equals(identity)))
            throw new BusinessException("色号已建档（包括已停用档案），请编辑原档案");
        var dto=dto(old);dto.setItemId(id);dto.setItemValue(code);
        dto.setItemKey(old==null?code:old.get("itemKey").toString());
        String label=input.label()==null
                ? (old==null?code:Objects.toString(old.get("label"),code))
                : text(input.label(),100,code);
        dto.setLabel(label);
        // 色组改存 ext_data.groups；remark 仅作为旧单选数据来源，保存后清空避免第二真源。
        dto.setRemark("");
        try {
            var ext=old==null?json.createObjectNode():json.readTree(Objects.toString(old.get("extData"),"{}"));
            if(ext==null || !ext.isObject())ext=json.createObjectNode();
            ObjectNode node=(ObjectNode)ext;
            node.set("groups",json.valueToTree(groups));
            String book=optional(input.book(),50,"色卡");
            if(book==null)book=node.path("book").asText("");
            if(book.length()>50)throw new BusinessException("色卡名称过长");
            String source=optional(input.source(),50,"来源");
            if(source==null)source=old==null?"MANUAL":node.path("source").asText("");
            if(source.length()>50)throw new BusinessException("来源名称过长");
            node.put("hex",hex.isBlank()?null:hex);
            node.put("book",book.isBlank()?null:book);
            node.put("source",source.isBlank()?null:source);
            dto.setExtData(node.toString());
        } catch(JsonProcessingException e) { throw new BusinessException("原字典扩展资料损坏，请先修复"); }
        if(id==null)dictionaries.insertDictItem(dto);else dictionaries.updateDictItem(dto);
    }
    @Transactional(rollbackFor=Exception.class)
    public void active(long id,boolean active) {
        repository.lock();var dto=dto(find(repository.items(),id));dto.setItemId(id);
        dto.setIsActive(active?1:0);dictionaries.updateDictItem(dto);
    }
    private SysDictItemDTO dto(Map<String,Object> old) {
        var dto=new SysDictItemDTO();dto.setDictCode(ColorCode.DICTIONARY);
        dto.setIsActive(old==null?1:((Number)old.get("active")).intValue());
        dto.setSortOrder(old==null?0:((Number)old.get("sortOrder")).intValue());return dto;
    }
    private Map<String,Object> find(List<Map<String,Object>> rows,long id) {
        return rows.stream().filter(row->((Number)row.get("id")).longValue()==id).findFirst().orElseThrow(()->new BusinessException("色号档案不存在"));
    }
    private Map<String,Object> view(Map<String,Object> source) {
        var row=new LinkedHashMap<>(source);row.put("code",codeText(source.get("code").toString()));
        row.put("active",((Number)source.get("active")).intValue()==1);
        String legacy=Objects.toString(source.get("colorGroup"),"");
        try {
            JsonNode ext=json.readTree(Objects.toString(source.get("extData"),"{}"));
            row.put("groups",ColorCode.groups(ext,legacy));
            row.put("hex",ext==null?"":Objects.toString(ext.path("hex").asText(""),""));
            row.put("book",ext==null?"":Objects.toString(ext.path("book").asText(""),""));
            row.put("source",ext==null?"":Objects.toString(ext.path("source").asText(""),""));
        } catch(Exception e) {row.put("groups",ColorCode.groups(null,legacy));row.put("hex","");row.put("book","");row.put("source","");}
        row.remove("extData");row.remove("itemKey");row.remove("colorGroup");row.remove("group");return row;
    }
    private static String text(String value,int max,String fallback) {
        String result=Objects.toString(value,"").trim();if(result.length()>max)throw new BusinessException("色号资料过长");return result.isBlank()?fallback:result;
    }
    private String optional(String value,int max,String field) {
        if(value==null)return null;String result=value.trim();if(result.length()>max)throw new BusinessException(field+"名称过长");return result;
    }
    /** 参考色号按原写法保存/展示，只统一大小写与多余空白，不把 C/U 前的空格折叠掉。 */
    static String codeText(String value) {
        return value==null?"":value.trim().replaceAll("\\s+"," ").toUpperCase(Locale.ROOT);
    }
}
