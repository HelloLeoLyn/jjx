package com.jjx.production.mapper;

import com.jjx.production.domain.model.ManufacturingRequirementState.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import org.apache.ibatis.annotations.*;
import java.math.BigDecimal;
import java.util.List;

/** 需求聚合写模型；只操作本聚合三表，全部单表SQL。 */
@Mapper
public interface ManufacturingRequirementRepository {
    @Select("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=SCHEMA() AND table_name IN " +
            "('manufacturing_requirement','manufacturing_requirement_allocation','manufacturing_requirement_execution')")
    int installedTables();

    @Insert("INSERT INTO manufacturing_requirement(request_no,idempotency_key,request_hash,preview_hash,product_id,bom_id,demand_qty,demand_date,warehouse_id,status,input_snapshot,result_snapshot,create_by,update_by) " +
            "VALUES(#{requestNo},#{idempotencyKey},#{requestHash},#{previewHash},#{productId},#{bomId},#{demandQty},#{demandDate},#{warehouseId},#{status},#{inputSnapshot},#{resultSnapshot},#{createBy},#{createBy}) " +
            "ON DUPLICATE KEY UPDATE id=id")
    int insertRequest(Request request);
    @Select("SELECT * FROM manufacturing_requirement WHERE idempotency_key=#{key} FOR UPDATE")
    Request lockByKey(String key);
    @Select("SELECT * FROM manufacturing_requirement WHERE id=#{id} FOR UPDATE")
    Request lockRequest(Long id);
    @Select("SELECT * FROM manufacturing_requirement WHERE id=#{id}")
    Request request(Long id);
    @Select("SELECT * FROM manufacturing_requirement WHERE input_snapshot LIKE CONCAT('%\"sourceKey\":\"', #{sourceKey}, '\"%') " +
            "AND status IN ('SAVED','CONFIRMED') ORDER BY id DESC LIMIT 1")
    Request latestSourcePlan(@Param("sourceKey") String sourceKey);
    @Select("SELECT * FROM manufacturing_requirement ORDER BY id DESC LIMIT 100")
    List<Request> recent();
    @Update("UPDATE manufacturing_requirement SET bom_id=#{bomId},status=#{status},result_snapshot=#{resultSnapshot},reason=#{reason},update_by=#{updateBy},update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int updateRequest(Request request);

    @Insert("INSERT INTO manufacturing_requirement_allocation(requirement_id,node_key,item_type,item_source_id,inventory_item_id,supply_type,source_id,source_order_id,warehouse_id,unit,source_unit_factor,covered_qty,occupied_qty,consumed_qty,released_qty,parent_allocation_id,status,reason,create_by,update_by) " +
            "VALUES(#{requirementId},#{nodeKey},#{itemType},#{itemSourceId},#{inventoryItemId},#{supplyType},#{sourceId},#{sourceOrderId},#{warehouseId},#{unit},#{sourceUnitFactor},#{coveredQty},#{occupiedQty},0,0,#{parentAllocationId},#{status},#{reason},#{createBy},#{createBy})")
    @Options(useGeneratedKeys=true,keyProperty="id")
    int insertAllocation(Allocation row);
    @Select("SELECT * FROM manufacturing_requirement_allocation WHERE requirement_id=#{id} ORDER BY supply_type,source_id,id")
    List<Allocation> allocations(Long id);
    @Select("SELECT * FROM manufacturing_requirement_allocation WHERE supply_type=#{type} AND source_id=#{sourceId} AND status=#{active} ORDER BY requirement_id,id")
    List<Allocation> activeOnSource(@Param("type") SupplyType type,@Param("sourceId") Long sourceId,@Param("active") AllocationStatus active);
    @Select("SELECT * FROM manufacturing_requirement_allocation WHERE supply_type=#{type} AND source_order_id=#{id} AND status=#{active} ORDER BY requirement_id,id")
    List<Allocation> activeOnOrder(@Param("type") SupplyType type,@Param("id") Long id,@Param("active") AllocationStatus active);
    @Select("SELECT COALESCE(SUM(occupied_qty-consumed_qty-released_qty),0) FROM manufacturing_requirement_allocation WHERE supply_type=#{type} AND source_id=#{sourceId} AND status=#{active}")
    BigDecimal allocated(@Param("type") SupplyType type,@Param("sourceId") Long sourceId,@Param("active") AllocationStatus active);
    @Select("<script>SELECT source_id, SUM(occupied_qty-consumed_qty-released_qty) AS occupied_qty FROM manufacturing_requirement_allocation " +
            "WHERE supply_type=#{type} AND status=#{active} AND source_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> GROUP BY source_id</script>")
    List<Allocation> allocatedBySources(@Param("type") SupplyType type,@Param("ids") List<Long> ids,@Param("active") AllocationStatus active);
    @Select("<script>SELECT source_id,SUM(occupied_qty-released_qty) AS occupied_qty FROM manufacturing_requirement_allocation WHERE supply_type=#{type} AND source_id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> GROUP BY source_id</script>")
    List<Allocation> committedBySources(@Param("type") SupplyType type,@Param("ids") List<Long> ids);
    @Select("SELECT COALESCE(SUM(occupied_qty-released_qty),0) FROM manufacturing_requirement_allocation WHERE supply_type=#{type} AND source_id=#{sourceId}")
    BigDecimal committed(@Param("type") SupplyType type,@Param("sourceId") Long sourceId);
    @Update("UPDATE manufacturing_requirement_allocation SET consumed_qty=#{consumedQty},released_qty=#{releasedQty},status=#{status},reason=#{reason},update_by=#{updateBy},update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int updateAllocation(Allocation row);

    @Select("SELECT * FROM manufacturing_requirement_execution WHERE requirement_id=#{id} ORDER BY id")
    List<Execution> executions(Long id);
    @Select("SELECT * FROM manufacturing_requirement_execution WHERE document_type=#{type} AND document_id=#{id}")
    Execution executionOwner(@Param("type") DocumentType type,@Param("id") Long id);
    @Insert("INSERT INTO manufacturing_requirement_execution(requirement_id,node_key,document_type,document_id,document_no,quantity,unit,action_key,request_hash,create_by) " +
            "VALUES(#{requirementId},#{nodeKey},#{documentType},#{documentId},#{documentNo},#{quantity},#{unit},#{actionKey},#{requestHash},#{createBy})")
    @Options(useGeneratedKeys=true,keyProperty="id")
    int insertExecution(Execution row);
    @Select("SELECT * FROM manufacturing_requirement_execution WHERE action_key=#{actionKey}")
    Execution executionByAction(@Param("actionKey") String actionKey);
    @Select("SELECT COUNT(*) FROM manufacturing_requirement_execution WHERE document_type='PRODUCTION' AND document_id=#{workOrderId}")
    int countProductionExecutions(@Param("workOrderId") Long workOrderId);
    @Update("UPDATE manufacturing_requirement_execution SET requirement_id=#{requirementId},node_key=#{nodeKey}," +
            "document_no=#{documentNo},quantity=#{quantity},unit=#{unit},request_hash=#{requestHash} WHERE action_key=#{actionKey}")
    int updatePlanExecution(@Param("actionKey") String actionKey,@Param("requirementId") Long requirementId,
            @Param("nodeKey") String nodeKey,@Param("documentNo") String documentNo,
            @Param("quantity") BigDecimal quantity,@Param("unit") String unit,@Param("requestHash") String requestHash);
}
