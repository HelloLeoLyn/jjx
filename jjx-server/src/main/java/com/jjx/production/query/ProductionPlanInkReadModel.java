package com.jjx.production.query;

import com.jjx.engineering.printing.ink.InkDemandQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.util.*;

/** Read-only projection: frozen colour requirements come from the existing kit; amounts from the ink ledger query. */
@Component
@RequiredArgsConstructor
public class ProductionPlanInkReadModel {
    private final InkDemandQuery demands;
    public Map<String,Object> fromKit(Map<String,Object> kit) {
        if (!Boolean.TRUE.equals(kit.get("inkVerified"))) return unknown(Objects.toString(kit.get("inkMessage"),"油墨需求未核验，请检查冻结规范"));
        var colors=new LinkedHashMap<String,Map<String,Object>>();
        if (kit.get("checks") instanceof List<?> checks) for (var raw:checks) {
            if (!(raw instanceof Map<?,?> item) || !"INK".equals(item.get("resourceType"))) continue;
            String color=Objects.toString(item.get("resourceCode"),"");
            if (color.isBlank()) return unknown("冻结规范存在未填写色号，油墨需求未核验");
            colors.putIfAbsent(color,Map.of("processName",Objects.toString(item.get("processName"),"")));
        }
        try {
            var rows=new ArrayList<Map<String,Object>>();
            for (var amounts:demands.availability(colors.keySet())) {
                var row=new LinkedHashMap<String,Object>(amounts);row.putAll(colors.get(Objects.toString(row.get("colorNo"))));rows.add(row);
            }
            return Map.of("verified",true,"required",!colors.isEmpty(),"rows",rows);
        } catch (RuntimeException error) {return unknown("油墨库存读取失败，当前可用量未核验，请重试");}
    }
    public static Map<String,Object> unknown(String message) {return Map.of("verified",false,"message",message,"rows",List.of());}
}
