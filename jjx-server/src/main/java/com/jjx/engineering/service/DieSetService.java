package com.jjx.engineering.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieManagementMode;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieMemberStatus;
import com.jjx.engineering.repository.EngineeringDieSetRepository;
import lombok.RequiredArgsConstructor;
import java.util.*;

/** 持久化数量与清单规则的唯一实现；quantity从不改成套数。 */
@RequiredArgsConstructor
public class DieSetService {
    private final EngineeringDieSetRepository repository;
    private static final ObjectMapper JSON=new ObjectMapper();
    public record Definition(String managementMode,String setLabel,Integer quantity,List<Map<String,Object>> members) {}
    public Definition get(long id,boolean lock) {
        var row=repository.definition(id,lock); if(row==null)return null;
        return new Definition(text(row.get("management_mode")),text(row.get("set_label")),row.get("quantity") instanceof Number n?n.intValue():null,decode(row.get("members_json")));
    }
    public static List<Map<String,Object>> decode(Object raw) {
        if(raw==null)return new ArrayList<>();
        try {return JSON.readValue(raw instanceof byte[] b?new String(b,java.nio.charset.StandardCharsets.UTF_8):raw.toString(),new TypeReference<List<Map<String,Object>>>(){});}
        catch(Exception ex){throw new BusinessException("套内清单无法读取，请核实档案");}
    }
    public Definition prepare(Map<String,Object> body,Definition previous) {
        String mode=text(body.get("managementMode"));
        if(mode==null)throw new BusinessException("请选择整套或单把管理方式；历史数量不会自动转换");
        try {DieManagementMode.valueOf(mode);}catch(Exception ex){throw new BusinessException("管理方式只能为整套或单把");}
        int quantity=positive(body.get("quantity"),"套内总把数");
        if(DieManagementMode.SINGLE.name().equals(mode)&&quantity!=1)throw new BusinessException("单把管理的总把数必须为1");
        String label=text(body.get("setLabel"));if(label!=null&&label.length()>50)throw new BusinessException("套装标识最多50字");
        Object raw=body.containsKey("members")?body.get("members"):previous==null?List.of():previous.members();
        if(!(raw instanceof List<?> list)||list.size()>200)throw new BusinessException("套内清单最多200行");
        List<Map<String,Object>> members=new ArrayList<>();Set<Long> projectIds=new HashSet<>();Set<String> keys=new HashSet<>();long count=0;
        for(Object value:(List<?>)raw) {
            if(!(value instanceof Map<?,?> row))throw new BusinessException("套内清单格式无效");
            String name=text(row.get("name"));if(name==null||name.length()>100)throw new BusinessException("套内清单名称必填且最多100字");
            int qty=positive(row.get("quantity"),"清单把数");count+=qty;
            String status=text(row.get("status"));if(status==null)status=DieMemberStatus.AVAILABLE.name();
            try{DieMemberStatus.valueOf(status);}catch(Exception ex){throw new BusinessException("套内状态无效");}
            String key=text(row.get("key"));if(key==null)key=UUID.randomUUID().toString();
            if(key.length()>64||!keys.add(key))throw new BusinessException("套内清单标识重复或过长");
            var member=new LinkedHashMap<String,Object>();member.put("key",key);member.put("name",name);member.put("quantity",qty);member.put("status",status);
            if(row.get("processId")!=null){long id=positive(row.get("processId"),"项目ID");projectIds.add(id);member.put("processId",id);}
            else if(text(row.get("processName"))!=null)throw new BusinessException("请从项目档案选择套内项目");
            String drawing=text(row.get("drawingNo"));if(drawing!=null&&drawing.length()>100)throw new BusinessException("图纸编号最多100字");member.put("drawingNo",drawing);
            String remark=text(row.get("remark"));if(remark!=null&&remark.length()>500)throw new BusinessException("套内备注最多500字");member.put("remark",remark);members.add(member);
        }
        if(count>quantity)throw new BusinessException("清单把数合计不得超过套内总把数；未填清单不代表缺件");
        var projects=repository.projects(projectIds);
        for(var member:members)if(member.get("processId") instanceof Number id){var project=projects.get(id.longValue());
            if(project==null||!(project.get("is_enabled") instanceof Number enabled)||enabled.intValue()!=1)throw new BusinessException("套内项目不存在或已停用");
            member.put("processName",project.get("process_name"));}
        return new Definition(mode,label,quantity,members);
    }
    public void save(long id,Definition value,String actor) {
        try{repository.save(id,value.managementMode(),value.setLabel(),value.quantity(),JSON.writeValueAsString(value.members()),actor);}
        catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new BusinessException("套内清单无法保存");}
    }
    public static int positive(Object raw,String label) {
        try{int n=new java.math.BigDecimal(String.valueOf(raw)).intValueExact();if(n>0)return n;}
        catch(Exception ignored){}throw new BusinessException(label+"必须为正整数");
    }
    public static String text(Object raw){if(raw==null)return null;String s=raw.toString().trim();return s.isEmpty()?null:s;}
}
