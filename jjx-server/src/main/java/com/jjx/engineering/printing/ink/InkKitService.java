package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.utils.Sha256Utils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;

/** 只按冻结的工序有效色号核验；不扣量、不预占、不回查当前样式。 */
@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class InkKitService {
    public static final String RESOURCE="INK";
    private final InkBatchQuery query;
    private final ObjectMapper json;
    public record Result(boolean verified,String message,List<Map<String,Object>> checks,List<Map<String,Object>> gaps) {}

    public Result checkOrder(long orderId) {
        try {return checkSnapshot(query.orderSnapshot(orderId));}
        catch(RuntimeException error) {log.warn("油墨核验读取失败，orderId={}",orderId,error);return new Result(false,"油墨核验失败，请稍后重试",List.of(),List.of());}
    }

    public Result checkRouting(JsonNode routing) {
        try {
            var snapshot=json.createObjectNode();var printing=snapshot.putArray("printingItems");
            collectRouting(routing.path("items"),printing);
            return checkSnapshot(snapshot.toString());
        } catch(RuntimeException error) {log.warn("工艺路线油墨预检失败",error);return new Result(false,"路线印刷资料格式无效，油墨需求未核验",List.of(),List.of());}
    }

    public Result checkProduct(long productId) {
        try { return checkRouting(query.productRouting(productId)); }
        catch(RuntimeException error) {log.warn("产品油墨预检失败，productId={}",productId,error);return new Result(false,"产品油墨需求未核验，请检查当前路线或重试",List.of(),List.of());}
    }

    private void collectRouting(JsonNode rows,com.fasterxml.jackson.databind.node.ArrayNode target) {
        if(!rows.isArray()) return;
        for(var row:rows) {
            if("PRINT".equals(row.path("majorCategory").asText())) {
                var value=row.deepCopy();
                if(value instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
                    object.set("routingItemId",row.path("itemId"));
                    var raw=row.path("printRequirements");
                    try {object.set("requirements",raw.isTextual()?json.readTree(raw.asText()):raw);}
                    catch(com.fasterxml.jackson.core.JsonProcessingException error) {throw new com.jjx.common.exception.BusinessException("路线印刷要求格式无效");}
                    target.add(object);
                }
            }
            collectRouting(row.path("children"),target);
        }
    }

    /** 开工门禁：只读取工单冻结规范必需色号，不计算全局库存可用量；无印刷需求时 verified=true 且 colors 为空。 */
    public RequiredColors requiredColors(long orderId) {
        try {
            var parsed=snapshotRequirements(query.orderSnapshot(orderId));
            if(!parsed.verified()) return new RequiredColors(false,parsed.message(),Set.of());
            Set<String> colors=new LinkedHashSet<>();
            for(var color:parsed.required().keySet()) if(!color.isBlank()) colors.add(ColorCode.normalize(color));
            return new RequiredColors(true,null,colors);
        } catch(Exception error) {
            log.warn("油墨核验读取失败，orderId={}",orderId,error);
            return new RequiredColors(false,"油墨核验失败，请稍后重试",Set.of());
        }
    }

    public Result checkSnapshot(String raw) {
        try {
            var parsed=snapshotRequirements(raw);
            if(parsed.required()==null) return new Result(false,parsed.message(),List.of(),List.of());
            Map<String,Map<String,Object>> required=parsed.required();
            Set<String> colors=new LinkedHashSet<>(required.keySet());colors.removeIf(String::isBlank);
            Map<String,Integer> available=query.available(colors);
            List<Map<String,Object>> checks=new ArrayList<>(),gaps=new ArrayList<>();
            for(var entry:required.entrySet()) {
                Map<String,Object> item=entry.getValue();
                int count=entry.getKey().isBlank()?0:available.getOrDefault(entry.getKey(),0);
                item.put("need",1);item.put("available",count);item.put("gap",count>0?0:1);checks.add(item);
                if(count==0) gaps.add(item);
            }
            return new Result(parsed.verified(),parsed.verified()?null:parsed.message(),checks,gaps);
        } catch(Exception error) {log.warn("油墨规范核验失败",error);return new Result(false,"油墨核验失败，请稍后重试",List.of(),List.of());}
    }

    private SnapshotRequirements snapshotRequirements(String raw) throws Exception {
        if(raw==null) return new SnapshotRequirements(false,"缺少规范快照，油墨需求未核验",null);
        JsonNode snapshot=json.readTree(raw);
        JsonNode printing=snapshot.path("printingItems");
        if(!printing.isArray()) return new SnapshotRequirements(false,"规范缺少印刷需求，油墨需求未核验",null);
        Map<String,Map<String,Object>> required=new LinkedHashMap<>();
        boolean verified=true;
        for(JsonNode row:printing) {
            var frozenStyles=json.createArrayNode();
            appendFrozenStyles(frozenStyles,row.path("filmStyleJson"),null);
            for(var source:row.path("plateSources")) appendFrozenStyles(frozenStyles,source.path("styles"),source.get("versionId"));
            JsonNode styles=row.path("requirements").path("styles");
            if(!styles.isArray()||styles.isEmpty()) styles=frozenStyles;
            if(styles==null||!styles.isArray()||styles.isEmpty()) {add(required,"",row);verified=false;continue;}
            for(JsonNode style:styles) {
                String color=effectiveColor(style,frozenStyles);
                if(color.length()>100) color="";
                if(color.isBlank()) verified=false;
                add(required,color,row);
            }
        }
        return new SnapshotRequirements(verified,"印刷工序缺少色号，油墨需求未核验，请补齐规范",required);
    }
    public record RequiredColors(boolean verified,String message,Set<String> colors) {}
    private record SnapshotRequirements(boolean verified,String message,Map<String,Map<String,Object>> required) {}

    private void appendFrozenStyles(com.fasterxml.jackson.databind.node.ArrayNode target,JsonNode raw,JsonNode version) throws com.fasterxml.jackson.core.JsonProcessingException {
        JsonNode value=raw.isTextual()?json.readTree(raw.asText()):raw;
        if(value!=null&&value.isObject()) value=value.path("styles");
        if(value==null||!value.isArray()) return;
        for(var item:value) {
            if(!(item instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) continue;
            var copy=object.deepCopy();if(version!=null&&!copy.has("versionId"))copy.set("versionId",version);target.add(copy);
        }
    }

    private String effectiveColor(JsonNode selected,JsonNode frozen) {
        // 显式空覆盖必须保持空，不能偷偷回退成来源色号。
        if(selected.has("inkColor")) return InkBatchService.color(selected.path("inkColor").asText(""));
        if(selected.has("colorNo")) return InkBatchService.color(selected.path("colorNo").asText(""));
        for(var source:frozen) {
            boolean sameId=selected.hasNonNull("styleId")&&selected.path("styleId").equals(source.path("styleId"));
            boolean sameNo=selected.hasNonNull("styleNo")&&selected.path("styleNo").equals(source.path("styleNo"))
                && (!selected.hasNonNull("versionId")||selected.path("versionId").equals(source.path("versionId")));
            if(sameId||sameNo) return InkBatchService.color(source.has("inkColor")?source.path("inkColor").asText(""):source.path("colorNo").asText(""));
        }
        return "";
    }

    @SuppressWarnings("unchecked")
    private void add(Map<String,Map<String,Object>> required,String color,JsonNode row) {
        Map<String,Object> item=required.computeIfAbsent(color,key->{
            Map<String,Object> value=new LinkedHashMap<>();value.put("resourceType",RESOURCE);
            value.put("resourceKey","INK:"+Sha256Utils.ofText(key).substring(0,40));
            value.put("resourceCode",key);value.put("resourceName",key.isBlank()?"色号未填写":"色号 "+key);
            value.put("routingItemId",row.path("routingItemId").asLong());value.put("processName",row.path("processName").asText());
            value.put("unit","色");value.put("routingItemIds",new ArrayList<Long>());value.put("processNames",new ArrayList<String>());value.put("processRefs",new ArrayList<Map<String,Object>>());return value;
        });
        ((List<Long>)item.get("routingItemIds")).add(row.path("routingItemId").asLong());
        ((List<String>)item.get("processNames")).add(row.path("processName").asText());
        var reference=Map.<String,Object>of("routingItemId",row.path("routingItemId").asLong(),"processName",row.path("processName").asText());
        var refs=(List<Map<String,Object>>)item.get("processRefs");if(!refs.contains(reference)) refs.add(reference);
        String names=String.join("、",new LinkedHashSet<>((List<String>)item.get("processNames")));
        item.put("processName",names.length()>100?names.substring(0,97)+"…":names);
    }
}
