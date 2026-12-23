package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.core.JsonProcessingException;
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
    public record Input(String code,String label,String group,String hex,String book,String source) {
        public Input(String code,String label,String group,String hex){this(code,label,group,hex,null,null);}
    }
    public Map<String,Object> list(String keyword,Boolean active,int page,int size) {
        return list(keyword,active,null,page,size);
    }
    private static final List<String> STANDARD_GROUPS = List.of("黄","橙","红","粉","紫","蓝","绿","棕","灰","黑","白","金属","荧光");

    public Map<String,Object> list(String keyword,Boolean active,String book,int page,int size) {
        return list(keyword,active,book,null,false,page,size);
    }
    /** 色组为持久化字典属性：精确筛选在分页之前；候选来自标准分类与已有档案，不让前端全量拉色号。 */
    public Map<String,Object> list(String keyword,Boolean active,String book,String group,Boolean ungrouped,int page,int size) {
        String kw=Objects.toString(keyword,"").trim().toUpperCase(Locale.ROOT);
        String bookFilter=Objects.toString(book,"").trim();
        String groupFilter=Objects.toString(group,"").trim();
        if(Boolean.TRUE.equals(ungrouped) && !groupFilter.isEmpty()) throw new BusinessException("未分组与指定色组不能同时筛选");
        var all=repository.items().stream().map(this::view).toList();
        var options=new LinkedHashSet<>(STANDARD_GROUPS);
        all.stream().map(row->Objects.toString(row.get("group"),"").trim()).filter(value->!value.isEmpty())
                .sorted().forEach(options::add);
        var rows=all.stream()
                .filter(row->active==null || active.equals(row.get("active")))
                .filter(row->bookFilter.isBlank() || Objects.toString(row.get("book"),"").equalsIgnoreCase(bookFilter))
                .filter(row->groupFilter.isEmpty() || Objects.toString(row.get("group"),"").trim().equalsIgnoreCase(groupFilter))
                .filter(row->!Boolean.TRUE.equals(ungrouped) || Objects.toString(row.get("group"),"").isBlank())
                .filter(row->kw.isBlank() || List.of("code","label","group","hex","book","source").stream()
                        .anyMatch(key->Objects.toString(row.get(key),"").toUpperCase(Locale.ROOT).contains(kw))).toList();
        int limit=Math.max(1,Math.min(size,100)),offset=(Math.max(1,Math.min(page,100000))-1)*limit;
        return Map.of("records",rows.subList(Math.min(offset,rows.size()),Math.min(offset+limit,rows.size())),
                "total",rows.size(),"groups",new ArrayList<>(options));
    }
    /** 常见色系名称统一保存；非标准名称仍原样保留，允许客户自定义分组。 */
    private String normalizeGroup(String raw) {
        String value=text(raw,500,"");
        String base=value.replaceFirst("(?:色组|色系|色|系|组)$", "");
        return STANDARD_GROUPS.contains(base)?base:value;
    }
    @Transactional(rollbackFor=Exception.class)
    public void save(Long id,Input input) {
        if(input==null)throw new BusinessException("缺少色号资料");
        String code=codeText(input.code());
        if(code.isEmpty() || code.length()>50)throw new BusinessException("色号须为1至50字");
        String identity=ColorCode.normalize(code);
        String hex=Objects.toString(input.hex(),"").trim().toUpperCase(Locale.ROOT);
        if(!hex.isBlank() && !hex.matches("#[0-9A-F]{6}"))throw new BusinessException("屏幕色值须为#RRGGBB");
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
        dto.setLabel(label);dto.setRemark(normalizeGroup(input.group()));
        try {
            var ext=old==null?json.createObjectNode():json.readTree(Objects.toString(old.get("extData"),"{}"));
            if(ext==null || !ext.isObject())ext=json.createObjectNode();
            ObjectNode node=(ObjectNode)ext;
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
        row.put("active",((Number)source.get("active")).intValue()==1);row.put("group",source.get("colorGroup"));
        try {
            var ext=json.readTree(Objects.toString(source.get("extData"),"{}"));
            row.put("hex",Objects.toString(ext.path("hex").asText(""),""));
            row.put("book",Objects.toString(ext.path("book").asText(""),""));
            row.put("source",Objects.toString(ext.path("source").asText(""),""));
        } catch(Exception e) {row.put("hex","");row.put("book","");row.put("source","");}
        row.remove("extData");row.remove("itemKey");return row;
    }
    private String text(String value,int max,String fallback) {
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
