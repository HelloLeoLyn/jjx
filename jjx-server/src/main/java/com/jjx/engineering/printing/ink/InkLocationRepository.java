package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.location.LocationHierarchyPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 油墨位置扩展聚合。主数据仍由inventory库位聚合维护，不写库存容量或流水。 */
@Repository
@RequiredArgsConstructor
public class InkLocationRepository {
    private final JdbcTemplate jdbc;
    public record Place(long id,long warehouseId,String code,String name,String status,Long parentId) {}
    public long warehouse(boolean exclusive) {
        var rows=jdbc.queryForList("SELECT warehouse_id FROM inventory_warehouse WHERE warehouse_code='WH-INK' AND status=?"
                +(exclusive?" FOR UPDATE":" FOR SHARE"),Long.class,String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()));
        require(rows.size()==1,"请先启用油墨仓WH-INK");return rows.getFirst();
    }
    public Place known(String code) {
        return one("SELECT location_id,warehouse_id,location_code,location_name,status,parent_id FROM inventory_storage_location WHERE location_code=?",
                "请选择已建档油墨位置，旧文本须先归类",code);
    }
    public Place load(long id) {
        return one("SELECT location_id,warehouse_id,location_code,location_name,status,parent_id FROM inventory_storage_location WHERE location_id=?",
                "请选择已建档油墨位置，旧文本须先归类",id);
    }
    private Place one(String sql,String message,Object arg) {
        var rows=jdbc.query(sql,(rs,n)->new Place(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getObject(6,Long.class)),arg);
        require(rows.size()==1,message);return rows.getFirst();
    }
    /** 调配保存/占用校验用：WH-INK 启用末级即可，不要求已登记 ink_location。 */
    public Place lock(String code,boolean enabled) {return lockById(known(code).id(),enabled,false);}
    /** 按 location_id 校验 WH-INK、层级启用、已登记（可选）与末级，并锁层级及扩展行。 */
    public Place lockById(long locationId,boolean enabled,boolean requireRegistered) {
        long warehouse=warehouse(false);Place place=load(locationId);
        require(place.warehouseId()==warehouse,"位置不属于油墨仓");
        // 仓库锁→主数据共享锁→扩展行锁；移库的两个扩展行由调用者按ID顺序锁。
        var seen=new HashSet<Long>();Place node=place;
        while(node!=null) {
            require(seen.add(node.id()),"位置层级异常");
            var rows=jdbc.queryForList("SELECT status,parent_id,warehouse_id FROM inventory_storage_location WHERE location_id=? FOR SHARE",node.id());
            require(!rows.isEmpty() && ((Number)rows.getFirst().get("warehouse_id")).longValue()==warehouse,"位置层级跨仓或缺失");
            if(enabled) require(StorageLocationStatusEnum.NORMAL.getCode().equals(rows.getFirst().get("status")),"位置或上级区域已停用");
            Object parent=rows.getFirst().get("parent_id");
            node=parent==null?null:load(((Number)parent).longValue());
        }
        // 已登记扩展行始终按ID顺序加锁（即使不要求已登记）；未登记位置由调用方 ensureRegistered 补登记。
        var extension=jdbc.queryForList("SELECT location_id FROM ink_location WHERE location_id=? FOR UPDATE",place.id());
        if(requireRegistered) require(!extension.isEmpty(),"位置尚未登记为油墨罐位");
        require(jdbc.queryForList("SELECT location_id FROM inventory_storage_location WHERE parent_id=?",place.id()).isEmpty(),"请选择末级油墨位置");
        return place;
    }
    public void register(long id,String area) {
        jdbc.update("INSERT INTO ink_location(location_id,area,capacity) VALUES(?,?,99) ON DUPLICATE KEY UPDATE area=VALUES(area)",id,area);
    }
    /** 首次作为调配位置使用时补登记油墨扩展（区域按标准名称推导，容量99）；已有记录保持原值。 */
    public void ensureRegistered(Place place) {
        var rows=jdbc.queryForList("SELECT location_id FROM ink_location WHERE location_id=? FOR UPDATE",place.id());
        if(!rows.isEmpty()) return;
        var segments=LocationHierarchyPolicy.nameSegments(place.name());
        String area=segments==null?"未分区":segments.area()+"区";
        jdbc.update("INSERT INTO ink_location(location_id,area,capacity) VALUES(?,?,99) ON DUPLICATE KEY UPDATE location_id=location_id",place.id(),area);
    }
    public String area(long id) {
        var rows=jdbc.queryForList("SELECT area FROM ink_location WHERE location_id=?",String.class,id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public boolean occupied(long id) {
        var place=load(id);
        return !jdbc.queryForList("SELECT batch_id FROM ink_batch WHERE status=? AND (location_id=? OR (location_id IS NULL AND tank_no=?))",
                InkBatchStatus.AVAILABLE.name(),place.id(),place.code()).isEmpty();
    }
    public boolean managed(long id) {return !jdbc.queryForList("SELECT location_id FROM ink_location WHERE location_id=?",id).isEmpty();}
    public void move(long batch,int revision,Place target,Integer slotNo) {
        require(jdbc.update("UPDATE ink_batch SET tank_no=?,location_id=?,slot_no=?,revision=revision+1,update_by=?,update_time=NOW(3) WHERE batch_id=? AND revision=?",
                target.code(),target.id(),slotNo,com.jjx.system.utils.SecurityUtils.getUsername(),batch,revision)==1,"批次已变化，请刷新");
    }
    public void history(long batch,Place from,Place to,Integer fromSlot,Integer toSlot,String actor,String reason,String legacyText) {
        jdbc.update("INSERT INTO ink_location_move(batch_id,from_location_id,to_location_id,from_code,to_code,from_slot,to_slot,operator,reason,move_time) VALUES(?,?,?,?,?,?,?,?,?,NOW(3))",
                batch,from==null?null:from.id(),to.id(),from==null?legacyText:from.code(),to.code(),fromSlot,toSlot,actor,reason);
    }
    private static void require(boolean ok,String message) {if(!ok)throw new BusinessException(message);}
}
