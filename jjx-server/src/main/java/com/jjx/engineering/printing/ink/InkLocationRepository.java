package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 油墨位置扩展聚合。主数据仍由inventory库位聚合维护，不写库存容量或流水。 */
@Repository
@RequiredArgsConstructor
public class InkLocationRepository {
    private final JdbcTemplate jdbc;
    public record Place(long id,long warehouseId,String code,String status,Long parentId) {}
    public long warehouse(boolean exclusive) {
        var rows=jdbc.queryForList("SELECT warehouse_id FROM inventory_warehouse WHERE warehouse_code='WH-INK' AND status=?"
                +(exclusive?" FOR UPDATE":" FOR SHARE"),Long.class,String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()));
        require(rows.size()==1,"请先启用油墨仓WH-INK");return rows.getFirst();
    }
    public Place known(String code) {
        var rows=jdbc.query("SELECT location_id,warehouse_id,location_code,status,parent_id FROM inventory_storage_location WHERE location_code=?",
                (rs,n)->new Place(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getObject(5,Long.class)),code);
        require(rows.size()==1,"请选择已建档油墨位置，旧文本须先归类");return rows.getFirst();
    }
    public Place lock(String code,boolean enabled) {
        long warehouse=warehouse(false);Place place=known(code);
        require(place.warehouseId()==warehouse,"位置不属于油墨仓");
        // 仓库锁→主数据共享锁→扩展行锁；移库的两个扩展行由调用者按ID顺序锁。
        var seen=new HashSet<Long>();Place node=place;
        while(node!=null) {
            require(seen.add(node.id()),"位置层级异常");
            var rows=jdbc.queryForList("SELECT status,parent_id,warehouse_id FROM inventory_storage_location WHERE location_id=? FOR SHARE",node.id());
            require(!rows.isEmpty() && ((Number)rows.getFirst().get("warehouse_id")).longValue()==warehouse,"位置层级跨仓或缺失");
            if(enabled) require(StorageLocationStatusEnum.NORMAL.getCode().equals(rows.getFirst().get("status")),"位置或上级区域已停用");
            Object parent=rows.getFirst().get("parent_id");
            if(parent==null)node=null;
            else {
                var parents=jdbc.query("SELECT location_id,warehouse_id,location_code,status,parent_id FROM inventory_storage_location WHERE location_id=?",
                    (rs,n)->new Place(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getObject(5,Long.class)),((Number)parent).longValue());
                require(!parents.isEmpty(),"上级位置缺失");node=parents.getFirst();
            }
        }
        require(!jdbc.queryForList("SELECT location_id FROM ink_location WHERE location_id=? AND capacity=1 FOR UPDATE",place.id()).isEmpty(),"位置尚未登记为油墨罐位");
        require(jdbc.queryForList("SELECT location_id FROM inventory_storage_location WHERE parent_id=?",place.id()).isEmpty(),"请选择末级油墨位置");
        return place;
    }
    public void register(long id,String area) {
        jdbc.update("INSERT INTO ink_location(location_id,area,capacity) VALUES(?,?,1) ON DUPLICATE KEY UPDATE area=VALUES(area)",id,area);
    }
    public boolean occupied(long id) {
        String code=jdbc.queryForObject("SELECT location_code FROM inventory_storage_location WHERE location_id=?",String.class,id);
        return !jdbc.queryForList("SELECT batch_id FROM ink_batch WHERE tank_no=? AND status=?",code,InkBatchStatus.AVAILABLE.name()).isEmpty();
    }
    public boolean managed(long id) {return !jdbc.queryForList("SELECT location_id FROM ink_location WHERE location_id=?",id).isEmpty();}
    public void move(long batch,int revision,Place target) {
        require(jdbc.update("UPDATE ink_batch SET tank_no=?,revision=revision+1,update_by=?,update_time=NOW(3) WHERE batch_id=? AND revision=?",
                target.code(),com.jjx.system.utils.SecurityUtils.getUsername(),batch,revision)==1,"批次已变化，请刷新");
    }
    public void history(long batch,Place from,Place to,String actor,String reason,String legacyText) {
        jdbc.update("INSERT INTO ink_location_move(batch_id,from_location_id,to_location_id,from_code,to_code,operator,reason,move_time) VALUES(?,?,?,?,?,?,?,NOW(3))",
                batch,from==null?null:from.id(),to.id(),from==null?legacyText:from.code(),to.code(),actor,reason);
    }
    private static void require(boolean ok,String message) {if(!ok)throw new BusinessException(message);}
}
