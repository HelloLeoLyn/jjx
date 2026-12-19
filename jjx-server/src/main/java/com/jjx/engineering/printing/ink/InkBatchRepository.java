package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/** 写模型聚合：主表与配方子表；不跨聚合 JOIN。 */
@Repository
@RequiredArgsConstructor
public class InkBatchRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public record Batch(long id, int revision, InkBatchStatus status, ObjectNode content) {}

    public Batch lock(long id) {
        List<Batch> rows = jdbc.query("SELECT batch_id,revision,status,content_json,tank_no,color_no,remaining_grams,product_id,source_type,source_id,source_no,source_process,batch_no,location_id,slot_no FROM ink_batch WHERE batch_id=? FOR UPDATE",
            (rs, n) -> {var value=parse(rs.getString(4));value.put("tankNo",rs.getString(5));value.put("colorNo",rs.getString(6));value.put("status",rs.getString(3));value.put("remainingGrams",rs.getBigDecimal(7));if(rs.getString(13)!=null)value.put("batchNo",rs.getString(13));if(rs.getObject(14)!=null)value.put("locationId",rs.getLong(14));if(rs.getObject(15)!=null)value.put("slotNo",rs.getInt(15));else value.remove("slotNo");putLinkage(value,rs);return new Batch(rs.getLong(1),rs.getInt(2),InkBatchStatus.valueOf(rs.getString(3)),value);},id);
        if(rows.isEmpty()) throw new BusinessException(404,"油墨调配记录不存在");
        Batch batch=rows.getFirst();
        var materials=json.createArrayNode();
        jdbc.query("SELECT material_id,material_name,weight_grams FROM ink_batch_material WHERE batch_id=? ORDER BY line_no",rs->{
            var item=materials.addObject();if(rs.getObject(1)!=null)item.put("materialId",rs.getLong(1));item.put("name",rs.getString(2));item.put("weight",rs.getBigDecimal(3));
        },id);
        InkBatchRecipe.enrich(batch.content(),materials);
        return batch;
    }

    /**
     * 锁定油墨位置扩展行串行化建批/移库；最终由活动位置+序号唯一索引保证同位置同序号排他。
     * 不再反向锁其他批次，避免与批次编辑、移库形成死锁环。
     */
    public boolean hasAvailableBatch(String tankNo, Long excludeBatchId) {
        var location=new InkLocationRepository(jdbc).lock(tankNo,true);
        String sql = "SELECT batch_id FROM ink_batch WHERE status=? AND (location_id=? OR (location_id IS NULL AND tank_no=?))";
        if (excludeBatchId == null) {
            return !jdbc.queryForList(sql, Long.class, InkBatchStatus.AVAILABLE.name(), location.id(), location.code()).isEmpty();
        }
        return !jdbc.queryForList(sql + " AND batch_id<>?", Long.class,
            InkBatchStatus.AVAILABLE.name(), location.id(), location.code(), excludeBatchId).isEmpty();
    }

    /** 整格（slot_no 为空）是否已有可用批次；整格与按序号批次由服务层互斥。 */
    public boolean hasAvailableWholeCell(String tankNo, Long excludeBatchId) {
        var location=new InkLocationRepository(jdbc).lock(tankNo,true);
        String sql = "SELECT batch_id FROM ink_batch WHERE status=? AND slot_no IS NULL AND (location_id=? OR (location_id IS NULL AND tank_no=?))";
        if (excludeBatchId == null) {
            return !jdbc.queryForList(sql, Long.class, InkBatchStatus.AVAILABLE.name(), location.id(), location.code()).isEmpty();
        }
        return !jdbc.queryForList(sql + " AND batch_id<>?", Long.class,
            InkBatchStatus.AVAILABLE.name(), location.id(), location.code(), excludeBatchId).isEmpty();
    }

    /** 同位置同序号是否已有可用批次。 */
    public boolean hasAvailableSlot(String tankNo, int slotNo, Long excludeBatchId) {
        var location=new InkLocationRepository(jdbc).lock(tankNo,true);
        String sql = "SELECT batch_id FROM ink_batch WHERE status=? AND slot_no=? AND (location_id=? OR (location_id IS NULL AND tank_no=?))";
        if (excludeBatchId == null) {
            return !jdbc.queryForList(sql, Long.class, InkBatchStatus.AVAILABLE.name(), slotNo, location.id(), location.code()).isEmpty();
        }
        return !jdbc.queryForList(sql + " AND batch_id<>?", Long.class,
            InkBatchStatus.AVAILABLE.name(), slotNo, location.id(), location.code(), excludeBatchId).isEmpty();
    }

    /** 保存/更新统一解析位置：locationId 为权威；WH-INK 启用末级即可（不要求已登记油墨位），首次使用自动补登记扩展。 */
    public InkLocationRepository.Place requireLocation(ObjectNode value, boolean enabled) {
        var locations=new InkLocationRepository(jdbc);
        if(value.hasNonNull("locationId")) {
            long id=value.path("locationId").asLong();
            if(id<=0) throw new BusinessException("油墨位置无效");
            var place=locations.lockById(id,enabled,false);
            String tankNo=value.path("tankNo").asText("").trim();
            if(!tankNo.isEmpty() && !tankNo.equals(place.code())) throw new BusinessException("油墨位置与库位ID不一致");
            locations.ensureRegistered(place);
            return place;
        }
        var place=locations.lock(value.path("tankNo").asText(),enabled);
        locations.ensureRegistered(place);
        return place;
    }

    public long create(ObjectNode value, String actor) {
        value.put("colorNo",ColorSampleQuery.requireActive(jdbc,value.path("colorNo").asText()));
        var locations=new InkLocationRepository(jdbc);
        var place=requireLocation(value,true);value.put("tankNo",place.code());value.put("locationId",place.id());
        // remaining_grams 只是账本派生缓存：建批先落 0，随后由 IN 流水重算回写。
        jdbc.update("INSERT INTO ink_batch(tank_no,location_id,slot_no,batch_no,color_no,product_id,source_type,source_id,source_no,source_process,status,remaining_grams,revision,content_json,create_by,update_by,create_time,update_time) VALUES(?,?,?,?,?,?,?,?,?,?,?,0,1,?,?,?,NOW(3),NOW(3))",
            value.path("tankNo").asText(),value.path("locationId").asLong(),intOrNull(value,"slotNo"),value.path("batchNo").asText(),value.path("colorNo").asText(),longOrNull(value,"productId"),textOrNull(value,"sourceType"),
            longOrNull(value,"sourceId"),textOrNull(value,"sourceNo"),textOrNull(value,"sourceProcess"),
            value.path("status").asText(),metadata(value),actor,actor);
        Long id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        if(id==null) throw new BusinessException("新建调配记录失败");
        saveMaterials(id,value.path("materials"));
        locations.history(id,null,place,null,intOrNull(value,"slotNo"),actor,"调配创建",null);
        return id;
    }

    public void update(Batch before,ObjectNode value,String actor) {
        value.put("colorNo",ColorSampleQuery.requireActive(jdbc,value.path("colorNo").asText()));
        var place=requireLocation(value,InkBatchStatus.AVAILABLE.name().equals(value.path("status").asText()));
        value.put("tankNo",place.code());value.put("locationId",place.id());
        if(!before.content().path("tankNo").asText().equals(value.path("tankNo").asText()))
            throw new BusinessException("换位请通过油墨库存位置页移库");
        int changed=jdbc.update("UPDATE ink_batch SET tank_no=?,location_id=?,slot_no=?,color_no=?,product_id=?,source_type=?,source_id=?,source_no=?,source_process=?,status=?,revision=revision+1,content_json=?,update_by=?,update_time=NOW(3) WHERE batch_id=? AND revision=?",
            value.path("tankNo").asText(),value.path("locationId").asLong(),intOrNull(value,"slotNo"),value.path("colorNo").asText(),longOrNull(value,"productId"),textOrNull(value,"sourceType"),
            longOrNull(value,"sourceId"),textOrNull(value,"sourceNo"),textOrNull(value,"sourceProcess"),
            value.path("status").asText(),metadata(value),actor,before.id(),before.revision());
        if(changed!=1) throw new BusinessException(409,"调配记录已变化，请刷新后重试");
        jdbc.update("DELETE FROM ink_batch_material WHERE batch_id=?",before.id());
        saveMaterials(before.id(),value.path("materials"));
    }

    /**
     * 撤销调配：只改状态与审计内容（位置/配方/数量列不动；剩余量由账本红冲后重算归零）。
     * 调用方已持有行锁；red/红冲过程中 revision 会自增，因此此处不再用 revision 做二次 CAS。
     */
    public void cancel(Batch before,ObjectNode value,String actor) {
        int changed=jdbc.update("UPDATE ink_batch SET status=?,revision=revision+1,content_json=?,update_by=?,update_time=NOW(3) WHERE batch_id=?",
            value.path("status").asText(),metadata(value),actor,before.id());
        if(changed!=1) throw new BusinessException(409,"调配记录已变化，请刷新后重试");
    }

    /**
     * 派生剩余量回写：只由账本重算结果驱动，禁止任何入口直接改 remaining_grams。
     * 结存 0 记用完；盘盈/红冲使结存回升时恢复可用；已报废/已撤销批次保持终态，释放位置占用。
     */
    public void applyDerivedRemaining(long id, BigDecimal balance, String actor) {
        if (balance.signum() < 0) throw new BusinessException("油墨结存为负，操作被拒绝");
        String status = jdbc.queryForObject("SELECT status FROM ink_batch WHERE batch_id=?", String.class, id);
        boolean terminal=InkBatchStatus.VOID.name().equals(status)||InkBatchStatus.CANCELLED.name().equals(status);
        String next = terminal ? status
                : balance.signum() == 0 ? InkBatchStatus.EXHAUSTED.name() : InkBatchStatus.AVAILABLE.name();
        try {
            jdbc.update("UPDATE ink_batch SET remaining_grams=?,status=?,revision=revision+1,update_by=?,update_time=NOW(3) WHERE batch_id=?",
                    balance, next, actor, id);
        } catch (DuplicateKeyException error) {
            throw new BusinessException("该油墨位置该小格号已有可用批次，请先移库或作废旧批次后再盘盈");
        }
    }

    private void saveMaterials(long id,JsonNode materials) {
        int line=0;
        for(JsonNode item:materials) jdbc.update("INSERT INTO ink_batch_material(batch_id,line_no,material_id,material_name,weight_grams) VALUES(?,?,?,?,?)",
            id,++line,item.hasNonNull("materialId")?item.path("materialId").asLong():null,item.path("name").asText(),item.path("weight").decimalValue());
    }

    /** 产品/来源列与 JSON 快照同读，前端只需一套字段。 */
    static void putLinkage(ObjectNode value, java.sql.ResultSet rs) throws java.sql.SQLException {
        if (rs.getObject(8) != null) value.put("productId", rs.getLong(8));
        if (rs.getString(9) != null) value.put("sourceType", rs.getString(9));
        if (rs.getObject(10) != null) value.put("sourceId", rs.getLong(10));
        if (rs.getString(11) != null) value.put("sourceNo", rs.getString(11));
        if (rs.getString(12) != null) value.put("sourceProcess", rs.getString(12));
    }

    private static Long longOrNull(ObjectNode value, String key) {
        return value.hasNonNull(key) ? value.path(key).asLong() : null;
    }

    private static Integer intOrNull(ObjectNode value, String key) {
        return value.hasNonNull(key) ? value.path(key).asInt() : null;
    }

    private static String textOrNull(ObjectNode value, String key) {
        return value.hasNonNull(key) && !value.path(key).asText().isBlank() ? value.path(key).asText() : null;
    }

    private String metadata(ObjectNode value) {
        ObjectNode copy=value.deepCopy();copy.remove(java.util.List.of("materials","totalGrams","tankNo","locationId","slotNo","batchNo","colorNo","status","remainingGrams",
                "productId","productName","sourceType","sourceId","sourceNo","sourceProcess"));return copy.toString();
    }

    private ObjectNode parse(String raw) {
        try { return (ObjectNode)json.readTree(raw); }
        catch(Exception error) { throw new BusinessException("调配记录内容损坏，不能修改"); }
    }
}
