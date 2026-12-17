package com.jjx.inventory.location;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.enums.TransactionTypeEnum;
import com.jjx.inventory.enums.TransferItemStatusEnum;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.InventoryStockMutationService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.mapper.SysOperLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class LocationHierarchyService {
    /** 细分凭证直接过账；通用调拨入口不得再次审批、取消或改状态。 */
    public static void requireMutableTransfer(InventoryTransferOrder order) {
        if(order!=null && "location".equals(order.getTransferType()) && order.getTransferNo()!=null && order.getTransferNo().startsWith("LS"))
            throw new BusinessException("库位细分凭证已即时过账，不能再次提交、审批或取消；需要调整时请另建移库凭证");
    }
    private final LocationHierarchyMapper queries;
    private final LocationHierarchyPolicy policy;
    private final InventoryStorageLocationMapper locations;
    private final InventoryWarehouseMapper warehouses;
    private final InventoryStockItemMapper stocks;
    private final InventoryItemMapper items;
    private final InventoryStockMutationService mutations;
    private final InventoryTransferOrderMapper transfers;
    private final InventoryTransferItemMapper transferItems;
    private final SysOperLogMapper logs;
    private final ObjectMapper json;

    public record Balance(String unit,BigDecimal received,BigDecimal issued,BigDecimal quantity,BigDecimal reserved) { }
    public static class Node extends InventoryStorageLocation {
        public boolean leaf;
        public boolean hasChildren;
        public String path;
        public List<Balance> balances = new ArrayList<>();
        public List<Node> children = new ArrayList<>();
    }
    public record Allocation(Long stockItemId,int childIndex,BigDecimal quantity) { }
    public record Subdivision(List<InventoryStorageLocation> children,List<Allocation> allocations,Boolean confirmed) { }
    public record SubdivisionResult(Long transferId,String transferNo,List<Long> childIds) { }

    /** 所有树与收发存聚合在后端计算；不创建容量或库存的第二份真源。 */
    public List<Node> tree(Long warehouseId) {
        var index=requireIndex(warehouseId);
        var nodes=aggregate(warehouseId,index);
        var roots=new ArrayList<Node>();
        for(var node:nodes.values()) {
            if(node.getParentId()==null) roots.add(node);
            else {
                var parent=nodes.get(node.getParentId());
                if(parent==null) throw new BusinessException("上级库位不存在或不属于当前仓库");
                parent.children.add(node);
            }
        }
        return roots;
    }

    /** 仓库位置维护页逐层懒加载：只返回指定上级的直接下级（首屏 parentId=null 只返回区），不返回整棵子树。 */
    public List<Node> children(Long warehouseId, Long parentId) {
        var index=requireIndex(warehouseId);
        if(parentId!=null && !index.containsKey(parentId)) throw new BusinessException("上级库位不存在");
        var nodes=aggregate(warehouseId,index);
        return nodes.values().stream()
                .filter(node -> parentId==null ? node.getParentId()==null : parentId.equals(node.getParentId()))
                .toList();
    }

    /** 选择器远程搜索：只返回启用且末级的格，按名称/编码模糊匹配；默认 50 条。 */
    public List<InventoryStorageLocation> searchLeaves(Long warehouseId, String keyword, Integer limit) {
        var index=requireIndex(warehouseId);
        int size=limit==null?50:Math.max(1,Math.min(limit,200));
        String text=keyword==null?null:keyword.trim();
        if(text!=null && text.isEmpty()) text=null;
        String needle=text==null?null:text.toLowerCase(Locale.ROOT);
        var parentIds=new HashSet<Long>();
        for(var node:index.values()) if(node.getParentId()!=null) parentIds.add(node.getParentId());
        var result=new ArrayList<InventoryStorageLocation>();
        for(var location:index.values()) {
            if(!StorageLocationStatusEnum.NORMAL.getCode().equals(location.getStatus()) || parentIds.contains(location.getLocationId())) continue;
            if(!enabledAncestors(location,index)) continue;
            if(needle!=null) {
                String name=Objects.toString(location.getLocationName(),"").toLowerCase(Locale.ROOT);
                String code=Objects.toString(location.getLocationCode(),"").toLowerCase(Locale.ROOT);
                if(!name.contains(needle) && !code.contains(needle)) continue;
            }
            result.add(location);
            if(result.size()>=size) break;
        }
        return result;
    }

    private static boolean enabledAncestors(InventoryStorageLocation location, Map<Long,InventoryStorageLocation> index) {
        var visited=new HashSet<Long>();
        for(var node=location;node!=null;) {
            if(!StorageLocationStatusEnum.NORMAL.getCode().equals(node.getStatus())) return false;
            if(node.getParentId()==null) return true;
            if(!visited.add(node.getLocationId())) return false;
            var parent=index.get(node.getParentId());
            if(parent==null || !Objects.equals(parent.getWarehouseId(),location.getWarehouseId())) return false;
            node=parent;
        }
        return false;
    }

    private Map<Long,InventoryStorageLocation> requireIndex(Long warehouseId) {
        if(warehouseId==null || warehouses.selectById(warehouseId)==null) throw new BusinessException("请选择有效仓库");
        return policy.index(warehouseId);
    }

    /**
     * 先按 location_id 一次 GROUP BY 得到每个库位的直接收/发/存，再沿父子树向上累加；
     * 单位分别成列不跨单位相加，上级汇总与容量口径与改前一致。
     */
    private Map<Long,Node> aggregate(Long warehouseId, Map<Long,InventoryStorageLocation> index) {
        var nodes=new LinkedHashMap<Long,Node>();
        for(var location:index.values()) {
            var node=new Node(); BeanUtils.copyProperties(location,node);
            node.leaf=true; node.hasChildren=false;
            node.path=policy.path(location,index);
            nodes.put(location.getLocationId(),node);
        }
        var direct=new HashMap<Long,TreeMap<String,BigDecimal[]>>();
        for(var row:queries.balances(warehouseId)) {
            var id=locationId(row); if(id==null || !nodes.containsKey(id)) continue;
            var values=direct.computeIfAbsent(id,key->new TreeMap<>()).computeIfAbsent(unit(row),key->zeroArray());
            values[2]=values[2].add(decimal(row.get("quantity"))); values[3]=values[3].add(decimal(row.get("reserved")));
        }
        for(var row:queries.flows(warehouseId)) {
            var id=locationId(row); if(id==null || !nodes.containsKey(id)) continue;
            var values=direct.computeIfAbsent(id,key->new TreeMap<>()).computeIfAbsent(unit(row),key->zeroArray());
            values[0]=values[0].add(decimal(row.get("received"))); values[1]=values[1].add(decimal(row.get("issued")));
        }
        var totals=new HashMap<Long,TreeMap<String,BigDecimal[]>>();
        direct.forEach((id,values)->{
            var copy=new TreeMap<String,BigDecimal[]>();
            values.forEach((unit,amounts)->copy.put(unit,amounts.clone()));
            totals.put(id,copy);
        });
        var ordered=new ArrayList<>(index.values());
        var depths=new HashMap<Long,Integer>();
        for(var location:ordered) depths.put(location.getLocationId(),policy.ancestors(location,index).size());
        ordered.sort(Comparator.comparingInt((InventoryStorageLocation location)->depths.get(location.getLocationId())).reversed());
        for(var location:ordered) {
            var amount=totals.get(location.getLocationId());
            if(amount==null || location.getParentId()==null) continue;
            var parent=totals.computeIfAbsent(location.getParentId(),key->new TreeMap<>());
            amount.forEach((unit,values)->{
                var target=parent.computeIfAbsent(unit,key->zeroArray());
                for(int i=0;i<target.length;i++) target[i]=target[i].add(values[i]);
            });
        }
        for(var node:nodes.values()) {
            var values=totals.getOrDefault(node.getLocationId(),new TreeMap<>());
            values.forEach((unit,amount)->node.balances.add(new Balance(unit,amount[0],amount[1],amount[2],amount[3])));
            node.setUsedCapacity(null);
            if(Boolean.TRUE.equals(node.getCapacityEnabled()) && node.getCapacityUnit()!=null)
                node.setUsedCapacity(node.balances.stream().filter(value->node.getCapacityUnit().equals(value.unit())).map(Balance::quantity).reduce(BigDecimal.ZERO,BigDecimal::add));
        }
        for(var location:index.values()) {
            if(location.getParentId()==null) continue;
            var parent=nodes.get(location.getParentId());
            if(parent==null) throw new BusinessException("上级库位不存在或不属于当前仓库");
            parent.leaf=false; parent.hasChildren=true;
        }
        return nodes;
    }
    private static BigDecimal[] zeroArray(){return new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO};}
    private static BigDecimal decimal(Object value){return value==null?BigDecimal.ZERO:new BigDecimal(value.toString());}
    private static String unit(Map<String,Object> row){return Objects.toString(UnitCodes.normalize(Objects.toString(row.get("unit"),"")),"未设单位");}
    private static Long locationId(Map<String,Object> row){return row.get("location_id") instanceof Number id?id.longValue():null;}

    public List<Map<String,Object>> inventory(Long id) {
        if(locations.selectById(id)==null)throw new BusinessException("库位不存在");
        var rows=queries.inventory(id);
        if(rows.size()>500)throw new BusinessException("当前库位批次超过500条，请先分批移库后再细分");
        return rows;
    }

    /** 新建/编辑唯一入口；标准名称与编码在这里统一校验，绕过页面直接调接口同样被拒。
     *  2026-12-13（dev-20261213-016）：区/架/层/格由段生成，临时位走独立通道，旧的非标名称只在编辑自身时放行。 */
    @Transactional(rollbackFor=Exception.class)
    public InventoryStorageLocation saveNode(InventoryStorageLocation draft,String operator) {
        return saveNode(draft,operator,true);
    }

    @Transactional(rollbackFor=Exception.class)
    public InventoryStorageLocation saveNode(InventoryStorageLocation draft,String operator,boolean deriveParent) {
        if(draft==null)throw new BusinessException("库位不能为空");
        policy.lockWarehouse(draft.getWarehouseId());
        var old=draft.getLocationId()==null?null:locations.selectById(draft.getLocationId());
        if(draft.getLocationId()!=null && old==null)throw new BusinessException("库位不存在");
        if(old!=null && !Objects.equals(old.getWarehouseId(),draft.getWarehouseId())) throw new BusinessException("已有库位不能直接改所属仓库，请通过移库处理");
        var warehouse=warehouses.selectById(draft.getWarehouseId());
        if(warehouse==null)throw new BusinessException("所属仓库不存在");
        if(draft.getParentId()!=null && draft.getParentId()<=0)draft.setParentId(null);
        // 编辑时名称/编码由旧记录承接：前端不提交或清空都不能绕过标准校验。
        if(old!=null){
            if(draft.getLocationName()==null || draft.getLocationName().isBlank())draft.setLocationName(old.getLocationName());
            if(draft.getLocationCode()==null || draft.getLocationCode().isBlank())draft.setLocationCode(old.getLocationCode());
            if(draft.getLocationType()==null || draft.getLocationType().isBlank())draft.setLocationType(old.getLocationType());
        }
        draft.setLocationName(required(draft.getLocationName(),"库位名称",100));
        if(draft.getLocationType()==null || draft.getLocationType().isBlank())draft.setLocationType("normal");
        if(draft.getLocationType().length()>20)throw new BusinessException("库位类型不能超过20字");
        if(draft.getStatus()==null)draft.setStatus(old==null?StorageLocationStatusEnum.NORMAL.getCode():old.getStatus());
        validateStatus(draft.getStatus());
        boolean renamed=old==null
                || !Objects.equals(old.getLocationName(),draft.getLocationName())
                || !Objects.equals(old.getLocationCode(),draft.getLocationCode());
        if(renamed){
            if(old!=null && !Objects.equals(old.getLocationName(),draft.getLocationName()) && queries.children(old.getLocationId())>0)
                throw new BusinessException("有下级的位置不能改区/架/层/格；如需调整请另建标准位置");
            applyStandard(draft,old,warehouse,operator,deriveParent);
        }
        var index=policy.index(draft.getWarehouseId());
        policy.validateParent(draft,index);
        if(draft.getParentId()!=null && (old==null || !Objects.equals(old.getParentId(),draft.getParentId())) && queries.occupied(draft.getParentId())>0)
            throw new BusinessException("上级位置已有库存或预留，请使用“细分并分配库存”");
        if(old!=null && queries.children(old.getLocationId())>0 && queries.occupied(old.getLocationId())>0)
            throw new BusinessException("非末级存在直接库存，请先处理库存位置");
        if(StorageLocationStatusEnum.DISABLED.getCode().equals(draft.getStatus()))ensureCanDisable(draft.getLocationId(),index);
        if(draft.getRemark()!=null && draft.getRemark().length()>500)throw new BusinessException("备注不能超过500字");
        positiveOrEmpty(draft.getCapacity(),"容量"); positiveOrEmpty(draft.getWidth(),"宽"); positiveOrEmpty(draft.getHeight(),"高"); positiveOrEmpty(draft.getDepth(),"深");
        draft.setCapacityEnabled(Boolean.TRUE.equals(draft.getCapacityEnabled()));
        if(Boolean.TRUE.equals(draft.getCapacityEnabled())) {
            draft.setCapacityUnit(UnitCodes.requireDictUnit(draft.getCapacityUnit(),"容量单位"));
            policy.checkCapacity(draft,old==null?Set.of():policy.subtree(old.getLocationId(),index),queries.balances(draft.getWarehouseId()),null,BigDecimal.ZERO);
        } else draft.setCapacityUnit(null);
        draft.setLocationCode(required(draft.getLocationCode(),"库位编码",50));
        if(locations.selectCount(new LambdaQueryWrapper<InventoryStorageLocation>().eq(InventoryStorageLocation::getLocationCode,draft.getLocationCode())
                .ne(old!=null,InventoryStorageLocation::getLocationId,old==null?null:old.getLocationId()))>0) throw new BusinessException("库位编码已存在");
        draft.setUpdateBy(operator);draft.setUpdateTime(LocalDateTime.now());
        draft.setUsedCapacity(old==null?BigDecimal.ZERO:old.getUsedCapacity());
        if(old==null){draft.setCreateBy(operator);draft.setCreateTime(LocalDateTime.now());locations.insert(draft);}
        else {
            // 显式允许清空上级/容量配置；其余历史字段由旧记录承接。
            var update=new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryStorageLocation>();
            update.eq("location_id",old.getLocationId()).set("parent_id",draft.getParentId()).set("capacity",draft.getCapacity())
                    .set("capacity_unit",draft.getCapacityUnit()).set("width",draft.getWidth()).set("height",draft.getHeight()).set("depth",draft.getDepth()).set("remark",draft.getRemark());
            if(locations.update(draft,update)!=1)throw new BusinessException("库位保存失败");
        }
        // 移动有容量限制的子树时同时核查新上级，不能通过改父级绕过限制。
        var next=policy.index(draft.getWarehouseId());
        for(var node:policy.ancestors(draft,next))policy.checkCapacity(node,policy.subtree(node.getLocationId(),next),queries.balances(draft.getWarehouseId()),null,BigDecimal.ZERO);
        return locations.selectById(draft.getLocationId());
    }

    /** 标准段/临时位校验；新建时自动补齐区/架/层父节点。 */
    private void applyStandard(InventoryStorageLocation draft,InventoryStorageLocation old,InventoryWarehouse warehouse,String operator,boolean deriveParent){
        if(LocationHierarchyPolicy.TEMP_TYPE.equals(draft.getLocationType())){
            if(old!=null && !LocationHierarchyPolicy.TEMP_TYPE.equals(old.getLocationType()) && queries.children(old.getLocationId())>0)
                throw new BusinessException("改为临时位前须先清空下级位置");
            draft.setLocationName(LocationHierarchyPolicy.tempName(draft.getLocationName()));
            if(draft.getParentId()!=null)throw new BusinessException("临时位必须是一级位置，不能挂在其他位置下");
            String prefix=LocationHierarchyPolicy.requirePrefix(warehouse.getCodePrefix());
            String code=draft.getLocationCode();
            if(code==null || code.isBlank())draft.setLocationCode(prefix+"T-"+String.format("%04d",queries.codeFloor(prefix+"T-")+1));
            else if(!code.trim().matches("^"+prefix+"T-\\d{4}$"))throw new BusinessException("临时位编码须为 "+prefix+"T-0001 格式，不能自定义："+code);
            return;
        }
        var segments=LocationHierarchyPolicy.nameSegments(draft.getLocationName());
        if(segments==null)throw new BusinessException("库位名称须按“区/架/层/格”标准生成（如 F区-01架-03层-02格）；临时位请选择临时位类型："+draft.getLocationName());
        String prefix=LocationHierarchyPolicy.requirePrefix(warehouse.getCodePrefix());
        String expected=LocationHierarchyPolicy.standardCode(prefix,segments);
        String code=draft.getLocationCode();
        if(code==null || code.isBlank())draft.setLocationCode(expected);
        else if(!expected.equals(code.trim()))throw new BusinessException("库位编码须由区/架/层/格段生成，不能自定义（应为 "+expected+"）："+code);
        if(!deriveParent)return;
        var parentSegments=segments.truncate();
        Long parentId=parentSegments==null?null:ensureAncestor(draft.getWarehouseId(),prefix,parentSegments,operator);
        if(old==null){
            if(draft.getParentId()!=null && !Objects.equals(draft.getParentId(),parentId))
                throw new BusinessException("上级位置与所选区/架/层/格段不一致");
            draft.setParentId(parentId);
        } else if(parentId!=null)draft.setParentId(parentId);
    }

    /** 按标准段自动补齐上级；已存在则复用，不重复建节点。 */
    private Long ensureAncestor(Long warehouseId,String prefix,LocationHierarchyPolicy.Segments segments,String operator){
        String code=LocationHierarchyPolicy.standardCode(prefix,segments);
        var found=locations.selectOne(new LambdaQueryWrapper<InventoryStorageLocation>()
                .eq(InventoryStorageLocation::getWarehouseId,warehouseId)
                .eq(InventoryStorageLocation::getLocationCode,code).last("LIMIT 1"));
        if(found!=null)return found.getLocationId();
        var node=new InventoryStorageLocation();
        node.setWarehouseId(warehouseId);
        node.setLocationName(LocationHierarchyPolicy.standardName(segments));
        node.setLocationCode(code);
        node.setLocationType("normal");
        return saveNode(node,operator,true).getLocationId();
    }

    /** 批量生成：区单选，架/层/格各按 01–09 起止范围在一个事务内笛卡尔积生成末级格；
     *  已存在的格跳过，父节点复用/自动补齐。单区最多 9×9×9=729 个末级格。 */
    @Transactional(rollbackFor=Exception.class)
    public List<Long> generate(Long warehouseId,String area,Integer shelfFrom,Integer shelfTo,
                               Integer levelFrom,Integer levelTo,Integer cellFrom,Integer cellTo,String operator){
        LocationHierarchyPolicy.requireRange(shelfFrom,shelfTo,"架");
        LocationHierarchyPolicy.requireRange(levelFrom,levelTo,"层");
        LocationHierarchyPolicy.requireRange(cellFrom,cellTo,"格");
        var base=LocationHierarchyPolicy.formSegments(area,null,null,null);
        var warehouse=warehouses.selectById(warehouseId);
        if(warehouse==null)throw new BusinessException("请选择有效仓库");
        policy.lockWarehouse(warehouseId);
        String prefix=LocationHierarchyPolicy.requirePrefix(warehouse.getCodePrefix());
        var created=new ArrayList<Long>();
        for(int shelf=shelfFrom;shelf<=shelfTo;shelf++){
            for(int level=levelFrom;level<=levelTo;level++){
                for(int cell=cellFrom;cell<=cellTo;cell++){
                    var segments=base.child(shelf).child(level).child(cell);
                    String code=LocationHierarchyPolicy.standardCode(prefix,segments);
                    if(locations.selectOne(new LambdaQueryWrapper<InventoryStorageLocation>()
                            .eq(InventoryStorageLocation::getWarehouseId,warehouseId)
                            .eq(InventoryStorageLocation::getLocationCode,code).last("LIMIT 1"))!=null)continue;
                    var node=new InventoryStorageLocation();
                    node.setWarehouseId(warehouseId);
                    node.setLocationName(LocationHierarchyPolicy.standardName(segments));
                    node.setLocationCode(code);
                    node.setLocationType("normal");
                    created.add(saveNode(node,operator,true).getLocationId());
                }
            }
        }
        return created;
    }

    /** 旧参数兼容：单架单层 + 格号区间，转调新的三段范围生成（范围仍按 01–09 校验）。 */
    @Transactional(rollbackFor=Exception.class)
    public List<Long> generate(Long warehouseId,String area,String shelf,String level,Integer from,Integer to,String operator){
        return generate(warehouseId,area,legacySegment(shelf,"架"),legacySegment(shelf,"架"),
                legacySegment(level,"层"),legacySegment(level,"层"),from,to,operator);
    }

    private static Integer legacySegment(String value,String label){
        if(value==null || value.isBlank())throw new BusinessException("请选择"+label);
        if(!value.trim().matches("^\\d{2}$"))throw new BusinessException(label+"必须是两位数字："+value);
        return Integer.parseInt(value.trim());
    }

    private static String required(String value,String label,int max){if(value==null || value.isBlank() || value.length()>max)throw new BusinessException(label+"必填且最多"+max+"字");return value.trim();}
    private static void positiveOrEmpty(BigDecimal value,String label){if(value!=null && value.signum()<0)throw new BusinessException(label+"不能为负数");}
    private static void validateStatus(String status){if(!Set.of(StorageLocationStatusEnum.NORMAL.getCode(),StorageLocationStatusEnum.DISABLED.getCode()).contains(status))throw new BusinessException("库位状态无效");}
    private void ensureCanDisable(Long id,Map<Long,InventoryStorageLocation> index){if(id!=null)for(Long child:policy.subtree(id,index))if(queries.occupied(child)>0)throw new BusinessException("位置或下级存在库存/预留，不能停用");}

    @Transactional(rollbackFor=Exception.class)
    public void status(Long id,String status,String operator){var node=locations.selectById(id);if(node==null)throw new BusinessException("库位不存在");node.setStatus(status);saveNode(node,operator);}

    @Transactional(rollbackFor=Exception.class)
    public void batchStatus(List<Long> ids,String status,String operator){
        if(ids==null || ids.isEmpty() || ids.size()>1000)throw new BusinessException("请选择1至1000个位置");
        // 同批跨仓按仓库ID锁定，避免状态批量操作彼此逆序。
        var warehouseIds=new TreeSet<Long>();
        for(Long id:ids){var node=locations.selectById(id);if(node==null)throw new BusinessException("库位不存在");warehouseIds.add(node.getWarehouseId());}
        warehouseIds.forEach(policy::lockWarehouse);
        for(Long id:ids)status(id,status,operator);
    }

    @Transactional(rollbackFor=Exception.class)
    public void delete(Long id){
        var node=locations.selectById(id);if(node==null)throw new BusinessException("库位不存在");policy.lockWarehouse(node.getWarehouseId());
        if(queries.children(id)>0 || queries.batches(id)>0 || queries.history(id)>0 || queries.defaults(id)>0 || queries.summaryReferences(id)>0 || queries.inboundReferences(id)>0 || queries.outboundReferences(id)>0 || queries.transferReferences(id)>0)
            throw new BusinessException("该位置有下级、库存或历史引用，请保留记录；无库存时可停用");
        if(locations.deleteById(id)!=1)throw new BusinessException("库位删除失败");
    }

    /** 新增子位与移库同一事务；任何分配失败，子位、单据、余额、流水一起回滚。
     *  2026-12-13（dev-20261213-016）：子位名称/编码由标准段生成，调用方传入的名称不再采用。 */
    @Transactional(rollbackFor=Exception.class)
    public SubdivisionResult subdivide(Long id,Subdivision request,String operator,Long userId,String displayName){
        var parent=locations.selectById(id);if(parent==null)throw new BusinessException("上级库位不存在");policy.lockWarehouse(parent.getWarehouseId());
        parent=locations.selectById(id);
        if(!StorageLocationStatusEnum.NORMAL.getCode().equals(parent.getStatus()) || queries.children(id)>0)throw new BusinessException("请选择正常且尚无下级的位置进行细分");
        if(request==null || !Boolean.TRUE.equals(request.confirmed()) || request.children()==null || request.children().isEmpty() || request.children().size()>50)throw new BusinessException("请确认细分方案，子位置须为1至50个");
        var parentSegments=LocationHierarchyPolicy.nameSegments(parent.getLocationName());
        if(parentSegments==null)throw new BusinessException("该位置不是标准区/架/层/格节点，不能细分；请按标准新建位置后再分配库存");
        if(parentSegments.depth()>=4)throw new BusinessException("格已是最末级，不能再细分");
        var warehouse=warehouses.selectById(parent.getWarehouseId());
        if(warehouse==null)throw new BusinessException("所属仓库不存在");
        String prefix=LocationHierarchyPolicy.requirePrefix(warehouse.getCodePrefix());
        var sourceRows=stocks.selectList(new LambdaQueryWrapper<InventoryStockItem>().eq(InventoryStockItem::getLocationId,id).orderByAsc(InventoryStockItem::getItemId).last("FOR UPDATE"));
        sourceRows=sourceRows.stream().filter(row->decimal(row.getQuantity()).signum()!=0 || decimal(row.getReservedQuantity()).signum()!=0).toList();
        if(sourceRows.size()>500)throw new BusinessException("批次过多，请先分批移库");
        var sourceIndex=new HashMap<Long,InventoryStockItem>();sourceRows.forEach(row->sourceIndex.put(row.getItemId(),row));
        var allocations=request.allocations()==null?List.<Allocation>of():request.allocations();
        if(allocations.size()>5000)throw new BusinessException("分配记录过多");
        var totals=new HashMap<Long,BigDecimal>();var pairs=new HashSet<String>();
        for(var allocation:allocations){
            if(allocation==null || !sourceIndex.containsKey(allocation.stockItemId()) || allocation.childIndex()<0 || allocation.childIndex()>=request.children().size()
                    || allocation.quantity()==null || allocation.quantity().signum()<=0 || allocation.quantity().stripTrailingZeros().scale()>4
                    || !pairs.add(allocation.stockItemId()+":"+allocation.childIndex()))throw new BusinessException("库存分配记录无效或重复");
            totals.merge(allocation.stockItemId(),allocation.quantity(),BigDecimal::add);
        }
        for(var source:sourceRows){
            if(decimal(source.getReservedQuantity()).signum()!=0)throw new BusinessException("批次存在预留，请先处理占用再细分："+source.getBatchNo());
            if(source.getQuantity().signum()<0 || totals.getOrDefault(source.getItemId(),BigDecimal.ZERO).compareTo(source.getQuantity())!=0)throw new BusinessException("每批分配合计须等于原库存："+source.getBatchNo());
            if(source.getRollNo()!=null && allocations.stream().filter(row->row.stockItemId().equals(source.getItemId())).count()!=1)throw new BusinessException("物理卷只能整卷移动，不能拆成多个位置");
        }
        // 已占用父节点不能走普通新增；先以同仓根节点建子位，移空原位后再挂接。
        var children=new ArrayList<InventoryStorageLocation>();
        for(int i=0;i<request.children().size();i++){
            var child=request.children().get(i);
            if(child==null || child.getLocationId()!=null)throw new BusinessException("细分只能新建子位置");
            var segments=parentSegments.child(i+1);
            child.setWarehouseId(parent.getWarehouseId());child.setParentId(null);child.setStatus(StorageLocationStatusEnum.NORMAL.getCode());
            child.setLocationType("normal");
            child.setLocationName(LocationHierarchyPolicy.standardName(segments));
            child.setLocationCode(LocationHierarchyPolicy.standardCode(prefix,segments));
            children.add(saveNode(child,operator,false));
        }
        InventoryTransferOrder order=null;
        if(!allocations.isEmpty()){
            order=new InventoryTransferOrder();order.setTransferNo("LS"+UUID.randomUUID().toString().replace("-",""));order.setTransferType("location");
            order.setFromWarehouseId(parent.getWarehouseId());order.setToWarehouseId(parent.getWarehouseId());order.setFromLocationId(id);
            order.setTransferDate(LocalDate.now());order.setActualDate(LocalDate.now());order.setOrderStatus(InventoryOrderStatusEnum.COMPLETED.getValue());order.setApproveStatus(InventoryOrderStatusEnum.APPROVED.getValue());
            order.setApproverId(userId);order.setApproverName(displayName);order.setApproveTime(LocalDateTime.now());order.setApproveRemark("用户确认库位细分方案");
            order.setOutOperator(displayName);order.setInOperator(displayName);order.setOutTime(LocalDateTime.now());order.setInTime(LocalDateTime.now());
            order.setCreateBy(operator);order.setCreateTime(LocalDateTime.now());order.setRemark("库位细分："+parent.getLocationName());transfers.insert(order);
            for(var allocation:allocations)move(sourceIndex.get(allocation.stockItemId()),children.get(allocation.childIndex()),allocation.quantity(),order,operator,userId,displayName);
            var units=new HashSet<String>();BigDecimal total=BigDecimal.ZERO;BigDecimal amount=BigDecimal.ZERO;boolean knownCost=true;
            for(var source:sourceRows){units.add(UnitCodes.normalize(items.selectById(source.getInventoryItemId()).getUnit()));total=total.add(source.getQuantity());if(source.getUnitCost()==null)knownCost=false;else amount=amount.add(source.getUnitCost().multiply(source.getQuantity()));}
            // 不同单位的数量不能求和；成本缺失不能冒充0，显式清空数据库默认值。
            transfers.update(null,new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryTransferOrder>().eq("transfer_id",order.getTransferId())
                    .set("total_quantity",units.size()==1?total:null).set("total_amount",knownCost?amount:null));
        }
        for(var child:children){child.setParentId(id);saveNode(child,operator);}
        var log=new SysOperLog();log.setModule("库位管理");log.setBusinessType(BusinessType.UPDATE.getCode());log.setBizType("storage_location");log.setBizId(id.toString());log.setAction("细分并分配库存");
        log.setUsername(operator);log.setUserId(userId);log.setRealName(displayName);log.setStatus(com.jjx.common.enums.StatusEnum.NORMAL.getCode());log.setCreateTime(LocalDateTime.now());
        try{log.setDetail(json.writeValueAsString(Map.of("children",children.stream().map(InventoryStorageLocation::getLocationId).toList(),"allocations",allocations,"transferNo",order==null?"无库存移库":order.getTransferNo())));}catch(Exception e){throw new BusinessException("细分日志生成失败");}
        if(logs.insert(log)!=1)throw new BusinessException("细分日志保存失败");
        return new SubdivisionResult(order==null?null:order.getTransferId(),order==null?null:order.getTransferNo(),children.stream().map(InventoryStorageLocation::getLocationId).toList());
    }

    private void move(InventoryStockItem source,InventoryStorageLocation target,BigDecimal quantity,InventoryTransferOrder order,String operator,Long userId,String name){
        var identity=items.selectById(source.getInventoryItemId());if(identity==null)throw new BusinessException("库存物品不存在");
        var line=new InventoryTransferItem();line.setTransferId(order.getTransferId());line.setInventoryItemId(source.getInventoryItemId());line.setMaterialId(source.getMaterialId());line.setMaterialCode(source.getMaterialCode());line.setMaterialName(source.getMaterialName());
        line.setSpecification(identity.getSpecification());line.setUnit(identity.getUnit());line.setQuantity(quantity);line.setOutQuantity(quantity);line.setInQuantity(quantity);line.setUnitCost(source.getUnitCost());
        line.setAmount(source.getUnitCost()==null?null:source.getUnitCost().multiply(quantity));line.setBatchNo(source.getBatchNo());line.setFromLocationId(source.getLocationId());line.setToLocationId(target.getLocationId());line.setStatus(TransferItemStatusEnum.COMPLETED.getValue());transferItems.insert(line);
        var lots=new TreeSet<Long>(queries.stockLots(source.getItemId()));
        if(source.getSourceInboundItemId()!=null){var lot=queries.sourceLot(source.getSourceInboundItemId());if(lot!=null)lots.add(lot);}
        if(lots.size()>1)throw new BusinessException("批次检验来源不唯一，请先核对原入库凭证");
        Long lot=lots.isEmpty()?null:lots.first();
        mutations.applyDelta(source,quantity.negate(),transaction(order,line,TransactionTypeEnum.TRANSFER_OUT,userId,name,lot));
        var destination=new InventoryStockItem();BeanUtils.copyProperties(source,destination);destination.setItemId(null);destination.setLocationId(target.getLocationId());destination.setQuantity(BigDecimal.ZERO);destination.setReservedQuantity(BigDecimal.ZERO);destination.setCreateTime(null);destination.setUpdateTime(null);
        mutations.applyDelta(destination,quantity,transaction(order,line,TransactionTypeEnum.TRANSFER_IN,userId,name,lot));
    }
    private InventoryTransaction transaction(InventoryTransferOrder order,InventoryTransferItem line,TransactionTypeEnum type,Long userId,String name,Long lot){
        var tx=new InventoryTransaction();tx.setLotId(lot);tx.setTransactionType(type.getCode());tx.setSourceType("INVENTORY_TRANSFER");tx.setSourceId(order.getTransferId());tx.setSourceNo(order.getTransferNo());tx.setSourceItemId(line.getItemId());tx.setOperatorId(userId);tx.setOperatorName(name);tx.setUnitCost(line.getUnitCost());tx.setRemark("库位细分移库");return tx;
    }
}
