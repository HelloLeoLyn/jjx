package com.jjx.inventory.location;

import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

/** 库位结构与库存规则唯一入口；仓库行锁串行化结构修改、入账和容量判断。
 *  2026-12-13（dev-20261213-016）新增标准段命名/编码口径：区/架/层/格由段生成，临时位走独立通道。 */
@Service
@RequiredArgsConstructor
public class LocationHierarchyPolicy {
    /**
     * 标准名称：F区 / F区-01架 / F区-01架-03层 / F区-01架-03层-02格。
     * 00 是合法段值（缺段占位），非 00 段一律两位数字。
     */
    public static final Pattern STANDARD_NAME = Pattern.compile("^([A-Z])区(?:-(\\d{2})架(?:-(\\d{2})层(?:-(\\d{2})格)?)?)?$");
    /** 标准编码：RF / RF-R01 / RF-R01L03 / RF-R01L03B02；首字母为仓库用途码，第二位为区。 */
    public static final Pattern STANDARD_CODE = Pattern.compile("^([RFSKDWM][A-Z])(?:-R(\\d{2})(?:L(\\d{2})(?:B(\\d{2}))?)?)?$");
    /** 临时位编码：RT-0001（仓库用途码 + T + 4 位序号）。 */
    public static final Pattern TEMP_CODE = Pattern.compile("^([RFSKDWM])T-(\\d{4})$");
    /** 临时位类型值；与前端 LocationTypeEnum.temp 保持一致。 */
    public static final String TEMP_TYPE = "temp";
    public static final int TEMP_NAME_MAX = 20;
    private static final String TEMP_NAME_FORBIDDEN = "|";

    /** 库位标准段；缺段为 null（区必填）。depth = 区1/架2/层3/格4。 */
    public record Segments(String area, String shelf, String level, String cell) {
        public int depth() { return cell != null ? 4 : level != null ? 3 : shelf != null ? 2 : 1; }
        public Segments truncate() {
            return cell != null ? new Segments(area, shelf, level, null)
                    : level != null ? new Segments(area, shelf, null, null)
                    : shelf != null ? new Segments(area, null, null, null) : null;
        }
        /** 下一层的段，序号 1..99 以两位数字写入。 */
        public Segments child(int ordinal) {
            if (ordinal < 1 || ordinal > 99) throw new BusinessException("区/架/层/格 序号须在 01 至 99 之间");
            String value = String.format("%02d", ordinal);
            return depth() == 1 ? new Segments(area, value, null, null)
                    : depth() == 2 ? new Segments(area, shelf, value, null)
                    : depth() == 3 ? new Segments(area, shelf, level, value)
                    : null;
        }
    }

    private final LocationHierarchyMapper queries;
    private final InventoryStorageLocationMapper locations;
    private final InventoryItemMapper items;

    public void lockWarehouse(Long warehouseId) {
        if (warehouseId == null || queries.lockWarehouse(warehouseId) == null) throw new BusinessException("所属仓库不存在");
    }

    public Map<Long,InventoryStorageLocation> index(Long warehouseId) {
        var result = new LinkedHashMap<Long,InventoryStorageLocation>();
        queries.locations(warehouseId).forEach(row -> result.put(row.getLocationId(),row));
        return result;
    }

    public List<InventoryStorageLocation> ancestors(InventoryStorageLocation location, Map<Long,InventoryStorageLocation> tree) {
        var chain = new ArrayList<InventoryStorageLocation>(); var visited = new HashSet<Long>();
        for (var node=location; node!=null;) {
            if (node.getLocationId()!=null && !visited.add(node.getLocationId())) throw new BusinessException("库位上下级循环");
            chain.add(node);
            if (node.getParentId()==null) break;
            var parent=tree.get(node.getParentId());
            if (parent==null || !Objects.equals(parent.getWarehouseId(),location.getWarehouseId())) throw new BusinessException("上级库位不存在或不属于当前仓库");
            node=parent;
        }
        return chain;
    }

    public Set<Long> subtree(Long id, Map<Long,InventoryStorageLocation> tree) {
        var children=new HashMap<Long,List<Long>>();
        for(var node:tree.values())if(node.getParentId()!=null)children.computeIfAbsent(node.getParentId(),key->new ArrayList<>()).add(node.getLocationId());
        var ids=new HashSet<Long>();var pending=new ArrayDeque<Long>();pending.add(id);
        while(!pending.isEmpty()){Long next=pending.removeFirst();if(ids.add(next))pending.addAll(children.getOrDefault(next,List.of()));}
        return ids;
    }

    public String path(InventoryStorageLocation location,Map<Long,InventoryStorageLocation> tree){
        var chain=ancestors(location,tree);Collections.reverse(chain);
        return String.join(" / ",chain.stream().map(InventoryStorageLocation::getLocationName).toList());
    }

    public void validateParent(InventoryStorageLocation location, Map<Long,InventoryStorageLocation> tree) {
        for(var node:ancestors(location,tree)) {
            if(!StorageLocationStatusEnum.NORMAL.getCode().equals(node.getStatus()) && node!=location)
                throw new BusinessException("不能放在已停用的位置下面");
        }
    }

    public void validateIncoming(InventoryStockItem stock, BigDecimal delta) {
        if (stock.getLocationId()==null) return; // 保留历史未分配库位的账本口径。
        if(delta.signum()<0) {
            var outgoing=locations.selectById(stock.getLocationId());
            if(outgoing==null || !Objects.equals(outgoing.getWarehouseId(),stock.getWarehouseId()))throw new BusinessException("库存库位不存在或仓库不匹配");
            return;
        }
        var tree=new LinkedHashMap<Long,InventoryStorageLocation>();
        queries.locationsForUpdate(stock.getWarehouseId()).forEach(node->tree.put(node.getLocationId(),node));
        var location=tree.get(stock.getLocationId());
        if(location==null || !Objects.equals(location.getWarehouseId(),stock.getWarehouseId())) throw new BusinessException("库存库位不存在或仓库不匹配");
        var chain=ancestors(location,tree);
        if(chain.stream().anyMatch(node -> !StorageLocationStatusEnum.NORMAL.getCode().equals(node.getStatus())))
            throw new BusinessException("库位或上级位置已停用");
        if(queries.children(location.getLocationId())>0) throw new BusinessException("库存只能登记在没有下级的末级位置");
        var item=items.selectById(stock.getInventoryItemId());
        if(item==null)throw new BusinessException("库存物品不存在");
        if(chain.stream().noneMatch(node->Boolean.TRUE.equals(node.getCapacityEnabled())))return;
        UnitCodes.requireDictUnit(item.getUnit(),"库存记账单位");
        var scope=new HashSet<Long>();
        chain.stream().filter(node->Boolean.TRUE.equals(node.getCapacityEnabled())).forEach(node->scope.addAll(subtree(node.getLocationId(),tree)));
        var balances=queries.stockBalancesForUpdate(location.getWarehouseId()).stream()
                .filter(row->row.get("location_id") instanceof Number id && scope.contains(id.longValue())).toList();
        if(balances.stream().anyMatch(row->!(row.get("inventory_item_id") instanceof Number)))throw new BusinessException("范围内库存缺少计量身份，无法核对容量");
        var ids=balances.stream().map(row->((Number)row.get("inventory_item_id")).longValue()).distinct().toList();
        var units=new HashMap<Long,String>();
        if(!ids.isEmpty())items.selectBatchIds(ids).forEach(identity->units.put(identity.getInventoryItemId(),identity.getUnit()));
        for(var row:balances)row.put("unit",units.get(((Number)row.get("inventory_item_id")).longValue()));
        for(var node:chain) checkCapacity(node,subtree(node.getLocationId(),tree),balances,item.getUnit(),delta);
    }

    public void checkCapacity(InventoryStorageLocation node,Set<Long> ids,List<Map<String,Object>> balances,String incomingUnit,BigDecimal delta) {
        BigDecimal available=availableCapacity(node,ids,balances,incomingUnit);
        if(available!=null && delta.compareTo(available)>0) throw new BusinessException("超过位置容量："+node.getLocationName());
    }

    public BigDecimal availableCapacity(InventoryStorageLocation node,Set<Long> ids,List<Map<String,Object>> balances,String incomingUnit) {
        if(!Boolean.TRUE.equals(node.getCapacityEnabled()))return null;
        if(node.getCapacity()==null || node.getCapacity().signum()<=0) throw new BusinessException("启用容量管理时须填写大于0的容量");
        String unit=UnitCodes.requireDictUnit(node.getCapacityUnit(),"容量单位");
        if(incomingUnit!=null && !unit.equals(UnitCodes.normalize(incomingUnit)))throw new BusinessException("库存记账单位与容量单位不同，无法直接比较");
        BigDecimal used=BigDecimal.ZERO;
        for(var row:balances) {
            Object key=row.get("location_id");
            if(key==null || !ids.contains(((Number)key).longValue()))continue;
            BigDecimal quantity=new BigDecimal(row.get("quantity").toString());
            if(quantity.signum()==0)continue;
            if(!unit.equals(UnitCodes.normalize(Objects.toString(row.get("unit"),"")))) throw new BusinessException("范围内存在不同单位库存，不能直接相加计算容量");
            used=used.add(quantity);
        }
        return node.getCapacity().subtract(used);
    }

    // ───────────────── 标准段命名/编码（dev-20261213-016） ─────────────────

    /** 名称转标准段；非标准名称返回 null。 */
    public static Segments nameSegments(String name) {
        if (name == null) return null;
        var m = STANDARD_NAME.matcher(name);
        if (!m.matches()) return null;
        return new Segments(m.group(1), m.group(2), m.group(3), m.group(4));
    }

    /** 编码转标准段；非标准编码返回 null。 */
    public static Segments codeSegments(String code) {
        if (code == null) return null;
        var m = STANDARD_CODE.matcher(code);
        if (!m.matches()) return null;
        String prefix = m.group(1);
        return new Segments(prefix.substring(1), m.group(2), m.group(3), m.group(4));
    }

    public static String standardName(Segments segments) {
        var text = new StringBuilder(segments.area()).append('区');
        if (segments.shelf() != null) text.append('-').append(segments.shelf()).append('架');
        if (segments.level() != null) text.append('-').append(segments.level()).append('层');
        if (segments.cell() != null) text.append('-').append(segments.cell()).append('格');
        return text.toString();
    }

    public static String standardCode(String prefix, Segments segments) {
        var text = new StringBuilder(prefix).append(segments.area());
        if (segments.shelf() != null) text.append("-R").append(segments.shelf());
        if (segments.level() != null) text.append("L").append(segments.level());
        if (segments.cell() != null) text.append("B").append(segments.cell());
        return text.toString();
    }

    /**
     * 页面/导入传段 → 标准段。区必填；架/层/格必须逐级给出（不能跳段），
     * 非 00 段必须是两位数字，00 表示该段占位。
     */
    public static Segments formSegments(String area, String shelf, String level, String cell) {
        String a = trim(area);
        if (a == null) throw new BusinessException("请选择区域（A-Z）");
        if (!a.matches("^[A-Z]$")) throw new BusinessException("区域必须是单个大写字母 A-Z：" + area);
        String s = twoDigits(shelf, "架");
        String l = twoDigits(level, "层");
        String c = twoDigits(cell, "格");
        if (l != null && s == null) throw new BusinessException("选择层之前须先选择架");
        if (c != null && l == null) throw new BusinessException("选择格之前须先选择层");
        return new Segments(a, s, l, c);
    }

    /** 批量生成范围校验：每段仅允许 01–09，且起始不大于结束。 */
    public static void requireRange(Integer from, Integer to, String label) {
        if (from == null || to == null) throw new BusinessException("请填写" + label + "起始和结束");
        if (from < 1 || from > 9 || to < 1 || to > 9)
            throw new BusinessException(label + "须在 01 至 09 之间");
        if (from > to) throw new BusinessException(label + "起始不能大于结束");
    }

    private static String twoDigits(String value, String label) {
        String text = trim(value);
        if (text == null) return null;
        if (!text.matches("^\\d{2}$")) throw new BusinessException(label + "必须是两位数字（00 表示缺段）：" + value);
        return text;
    }

    private static String trim(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    /** 临时位名称：1-20 字、禁止 |（否则与分层路径分隔冲突）。 */
    public static String tempName(String name) {
        String text = trim(name);
        if (text == null) throw new BusinessException("临时位名称必填");
        if (text.length() > TEMP_NAME_MAX) throw new BusinessException("临时位名称最多" + TEMP_NAME_MAX + "字");
        if (text.contains(TEMP_NAME_FORBIDDEN)) throw new BusinessException("临时位名称不能包含 |");
        return text;
    }

    /** 仓库用途前缀缺失时不能生成标准编码。 */
    public static String requirePrefix(String codePrefix) {
        String prefix = trim(codePrefix);
        if (prefix == null || !prefix.matches("^[RFSKDWM]$"))
            throw new BusinessException("所属仓库未配置用途码（code_prefix：F/R/K/S/D/M/W），不能生成标准库位编码");
        return prefix;
    }
}
