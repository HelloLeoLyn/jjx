package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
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
    public record Input(String code,String label,String group,String hex) {}
    public Map<String,Object> list(String keyword,Boolean active,int page,int size) {
        String kw=Objects.toString(keyword,"").trim().toUpperCase(Locale.ROOT);
        var rows=repository.items().stream().map(this::view)
                .filter(row->active==null || active.equals(row.get("active")))
                .filter(row->kw.isBlank() || List.of("code","label","group","hex").stream()
                        .anyMatch(key->Objects.toString(row.get(key),"").toUpperCase(Locale.ROOT).contains(kw))).toList();
        int limit=Math.max(1,Math.min(size,100)),offset=(Math.max(1,Math.min(page,100000))-1)*limit;
        return Map.of("records",rows.subList(Math.min(offset,rows.size()),Math.min(offset+limit,rows.size())),"total",rows.size());
    }
    @Transactional(rollbackFor=Exception.class)
    public void save(Long id,Input input) {
        if(input==null)throw new BusinessException("缺少色号资料");
        String code=ColorCode.normalize(input.code());
        if(code.isEmpty() || code.length()>50)throw new BusinessException("色号须为1至50字");
        String hex=Objects.toString(input.hex(),"").trim().toUpperCase(Locale.ROOT);
        if(!hex.isBlank() && !hex.matches("#[0-9A-F]{6}"))throw new BusinessException("屏幕色值须为#RRGGBB");
        repository.lock();var rows=repository.items();
        Map<String,Object> old=id==null?null:find(rows,id);
        if(old!=null && !ColorCode.normalize(old.get("code").toString()).equals(code))
            throw new BusinessException("色号标识不可改名，请新增色号并停用旧档案");
        if(rows.stream().anyMatch(row->!Objects.equals(row.get("id"),id) && ColorCode.normalize(row.get("code").toString()).equals(code)))
            throw new BusinessException("色号已建档（包括已停用档案），请编辑原档案");
        var dto=dto(old);dto.setItemId(id);dto.setItemValue(code);
        dto.setItemKey(old==null?code:old.get("itemKey").toString());
        dto.setLabel(text(input.label(),100,code));dto.setRemark(text(input.group(),500,""));
        try {
            var ext=old==null?json.createObjectNode():json.readTree(Objects.toString(old.get("extData"),"{}"));
            if(ext==null || !ext.isObject())ext=json.createObjectNode();
            ((com.fasterxml.jackson.databind.node.ObjectNode)ext).put("hex",hex.isBlank()?null:hex);
            dto.setExtData(ext.toString());
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("原字典扩展资料损坏，请先修复"); }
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
        var row=new LinkedHashMap<>(source);row.put("code",ColorCode.normalize(source.get("code").toString()));
        row.put("active",((Number)source.get("active")).intValue()==1);row.put("group",source.get("colorGroup"));
        try { row.put("hex",json.readTree(Objects.toString(source.get("extData"),"{}")).path("hex").asText("")); }
        catch(Exception e) {row.put("hex","");}row.remove("extData");row.remove("itemKey");return row;
    }
    private String text(String value,int max,String fallback) {
        String result=Objects.toString(value,"").trim();if(result.length()>max)throw new BusinessException("色号资料过长");return result.isBlank()?fallback:result;
    }
}
