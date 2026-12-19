package com.jjx.inventory.location;

import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/** 只读试放。单位/上下级容量复用过账 Policy；本次分配只存在请求内，不预占、不写账。 */
@Service
@RequiredArgsConstructor
public class LocationPlacementService {
    private final LocationHierarchyPolicy policy;
    private final LocationHierarchyMapper queries;
    private final LocationPlacementQuery occupants;

    public record Incoming(String key,Long warehouseId,Long locationId,String materialCode,String unit,BigDecimal quantity,
                           Long fromWarehouseId,Long fromLocationId) {
        Incoming at(Long id) { return new Incoming(key,warehouseId,id,materialCode,unit,quantity,fromWarehouseId,fromLocationId); }
    }
    public record RowCheck(String key,Long locationId,boolean valid,boolean capacityKnown,String message) { }
    public record PlanCheck(boolean valid,List<RowCheck> rows,LocalDateTime checkedAt) { }
    public record OptionRequest(Long warehouseId,List<Incoming> incoming,String focusKey,String keyword,String filter,Integer offset,Integer limit,List<Long> includeIds) { }
    public record Option(Long locationId,Long warehouseId,String locationCode,String locationName,boolean occupied,
                         boolean sameMaterial,boolean disabled,String reason,boolean capacityKnown,String capacityText,String occupancyText,int rank) { }
    public record OptionPage(List<Option> records,int total) { }

    private record Context(Map<Long,InventoryStorageLocation> tree,List<Map<String,Object>> balances,Set<Long> parents) { }
    private Context context(Long warehouse) {
        if(warehouse==null)throw new BusinessException("请选择仓库");
        var tree=policy.index(warehouse);var parents=new HashSet<Long>();
        tree.values().forEach(node->{if(node.getParentId()!=null)parents.add(node.getParentId());});
        return new Context(tree,queries.balances(warehouse),parents);
    }
    private static List<Incoming> checkedRows(List<Incoming> rows) {
        if(rows==null)return List.of();
        if(rows.size()>1000)throw new BusinessException("一次最多预检1000行，请分批操作");
        var seen=new HashSet<String>();
        for(var row:rows) if(row==null || row.key()==null || !seen.add(row.key()) || row.warehouseId()==null || row.quantity()==null || row.quantity().signum()<0)
            throw new BusinessException("试放明细的标识、仓库、数量无效或重复");
        return rows;
    }
    public PlanCheck check(List<Incoming> incoming) {
        var rows=checkedRows(incoming);var contexts=new HashMap<Long,Context>();
        rows.forEach(row->contexts.computeIfAbsent(row.warehouseId(),this::context));
        return check(rows,contexts);
    }
    private PlanCheck check(List<Incoming> rows,Map<Long,Context> contexts) {
        var result=new ArrayList<RowCheck>();
        var projections=new HashMap<Long,List<Map<String,Object>>>();
        for(var warehouse:contexts.keySet()) {
            var projected=new ArrayList<Map<String,Object>>(contexts.get(warehouse).balances());
            for(var entry:rows) {
                if(Objects.equals(entry.fromWarehouseId(),warehouse) && entry.fromLocationId()!=null && entry.quantity().signum()>0)projected.add(balance(entry.fromLocationId(),entry.unit(),entry.quantity().negate()));
                if(Objects.equals(entry.warehouseId(),warehouse) && entry.locationId()!=null && entry.quantity().signum()>0)projected.add(balance(entry.locationId(),entry.unit(),entry.quantity()));
            }
            projections.put(warehouse,projected);
        }
        for(var row:rows) {
            if(row.quantity().signum()==0){result.add(new RowCheck(row.key(),row.locationId(),true,false,"本行无待入库数量"));continue;}
            var ctx=contexts.get(row.warehouseId());
            try {
                var chain=chain(row.locationId(),ctx);
                var projected=projections.get(row.warehouseId());
                boolean known=false;
                for(var node:chain) {
                    known|=Boolean.TRUE.equals(node.getCapacityEnabled());
                    policy.checkCapacity(node,policy.subtree(node.getLocationId(),ctx.tree()),projected,row.unit(),BigDecimal.ZERO);
                }
                result.add(new RowCheck(row.key(),row.locationId(),true,known,known?"本次分配未超已配置容量；确认时将重新校验":"容量未设置，需现场确认"));
            } catch(BusinessException ex) {result.add(new RowCheck(row.key(),row.locationId(),false,false,ex.getMessage()));}
        }
        return new PlanCheck(result.stream().allMatch(RowCheck::valid),result,LocalDateTime.now());
    }
    private static Map<String,Object> balance(Long id,String unit,BigDecimal quantity) {
        var row=new HashMap<String,Object>();row.put("location_id",id);row.put("unit",Objects.toString(unit,""));row.put("quantity",quantity);return row;
    }
    private List<InventoryStorageLocation> chain(Long id,Context ctx) {
        var location=ctx.tree().get(id);if(location==null)throw new BusinessException("请选择所属仓库的有效库位");
        if(ctx.parents().contains(id))throw new BusinessException("请选择没有下级的末级库位");
        var chain=policy.ancestors(location,ctx.tree());
        if(chain.stream().anyMatch(node->!StorageLocationStatusEnum.NORMAL.getCode().equals(node.getStatus())))throw new BusinessException("库位或上级位置已停用");
        return chain;
    }
    public OptionPage options(OptionRequest request) {
        if(request==null || request.warehouseId()==null)throw new BusinessException("请选择仓库");
        var rows=checkedRows(request.incoming());var ctx=context(request.warehouseId());
        var contexts=new HashMap<Long,Context>();contexts.put(request.warehouseId(),ctx);
        rows.forEach(row->contexts.computeIfAbsent(row.warehouseId(),this::context));
        var occupied=new HashMap<Long,List<Map<String,Object>>>();
        for(var row:occupants.occupants(request.warehouseId()))occupied.computeIfAbsent(((Number)row.get("location_id")).longValue(),k->new ArrayList<>()).add(row);
        var focus=rows.stream().filter(row->request.focusKey()==null?Objects.equals(row.warehouseId(),request.warehouseId()):request.focusKey().equals(row.key())).toList();
        var codes=new HashSet<String>();focus.forEach(row->{if(row.materialCode()!=null)codes.add(row.materialCode());});
        var all=new ArrayList<Option>();String keyword=Objects.toString(request.keyword(),"").trim().toLowerCase(Locale.ROOT);
        for(var node:ctx.tree().values()) {
            if(ctx.parents().contains(node.getLocationId()))continue;
            String label=Objects.toString(node.getLocationName(),"");String code=Objects.toString(node.getLocationCode(),"");
            if(!keyword.isEmpty() && !(label+" "+code).toLowerCase(Locale.ROOT).contains(keyword) && (request.includeIds()==null || !request.includeIds().contains(node.getLocationId())))continue;
            var existing=occupied.getOrDefault(node.getLocationId(),List.of());
            boolean same=!codes.isEmpty() && !existing.isEmpty() && existing.stream().allMatch(row->codes.contains(Objects.toString(row.get("material_code"),"")));
            var proposed=rows.stream().map(row->focus.contains(row)?row.at(node.getLocationId()):row).toList();
            var checks=check(proposed,contexts).rows();
            String reason=checks.stream().filter(check->focus.stream().anyMatch(row->row.key().equals(check.key()))).filter(check->!check.valid()).map(RowCheck::message).findFirst().orElse("");
            boolean known=false;String capacity="容量未设置，需现场确认";
            try {
                var chain=chain(node.getLocationId(),ctx);var parts=new ArrayList<String>();
                for(var ancestor:chain) if(Boolean.TRUE.equals(ancestor.getCapacityEnabled())) {
                    known=true;String unit=UnitCodes.normalize(ancestor.getCapacityUnit());
                    var remaining=policy.availableCapacity(ancestor,policy.subtree(ancestor.getLocationId(),ctx.tree()),ctx.balances(),null);
                    parts.add(ancestor.getLocationName()+" 剩余 "+remaining.stripTrailingZeros().toPlainString()+unit+" / 容量 "+ancestor.getCapacity().stripTrailingZeros().toPlainString()+unit);
                    if(remaining.signum()<=0 && reason.isEmpty() && focus.stream().noneMatch(row->row.quantity().signum()>0))reason="已满："+ancestor.getLocationName();
                }
                if(!parts.isEmpty())capacity=String.join("；",parts);
            } catch(BusinessException ex){if(reason.isEmpty())reason=ex.getMessage();}
            boolean disabled=!reason.isEmpty();int rank=disabled?9:same?0:existing.isEmpty()?1:2;
            var names=existing.stream().limit(3).map(row->Objects.toString(row.get("material_code"),"")+" "+Objects.toString(row.get("material_name"),"")+" · "+row.get("batch_count")+"批").toList();
            String summary=existing.isEmpty()?"空位（仍需核对尺寸与承重）":String.join("；",names)+(existing.size()>3?" 等"+existing.size()+"种物料":"");
            var option=new Option(node.getLocationId(),request.warehouseId(),code,label,!existing.isEmpty(),same,disabled,reason,known,capacity,summary,rank);
            String filter=Objects.toString(request.filter(),"recommended");
            boolean included=request.includeIds()!=null && request.includeIds().contains(node.getLocationId());
            if(included || switch(filter){case "empty"->existing.isEmpty();case "same"->same;case "all"->true;default->!disabled;})all.add(option);
        }
        all.sort(Comparator.comparingInt(Option::rank).thenComparing(Option::locationCode,Comparator.nullsLast(String::compareTo)));
        int offset=Math.max(0,Objects.requireNonNullElse(request.offset(),0));int limit=Math.max(1,Math.min(100,Objects.requireNonNullElse(request.limit(),30)));
        var page=new ArrayList<Option>(all.subList(Math.min(offset,all.size()),Math.min(all.size(),offset+limit)));
        if(request.includeIds()!=null)all.stream().filter(o->request.includeIds().contains(o.locationId())).filter(o->!page.contains(o)).forEach(page::add);
        return new OptionPage(page,all.size());
    }
}
