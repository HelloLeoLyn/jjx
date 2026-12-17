package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.util.*;

/** 写模型：需求头/行/预占/流水分配聚合。跨资源校验均单表，无跨聚合JOIN。 */
@Repository @RequiredArgsConstructor
public class InkDemandRepository {
    private final JdbcTemplate jdbc;
    public Map<String,Object> lock(long id) {
        var rows=jdbc.queryForList("SELECT demand_id,source_type,source_id,source_no,source_round_no,source_process_id,nature,status,request_id,command_hash FROM ink_demand WHERE demand_id=? FOR UPDATE",id);
        require(!rows.isEmpty(),"需求单不存在");return rows.getFirst();
    }
    public Map<String,Object> line(long id) {
        var rows=jdbc.queryForList("SELECT line_id,demand_id,color_no,demand_grams FROM ink_demand_line WHERE line_id=?",id);
        require(!rows.isEmpty(),"需求行不存在");return rows.getFirst();
    }
    public Map<String,Object> source(long id){return jdbc.queryForMap("SELECT source_type,source_id,source_no,source_round_no,source_process_id FROM ink_demand WHERE demand_id=?",id);}
    public BigDecimal allocated(long ledgerId){return jdbc.queryForObject("SELECT COALESCE(SUM(grams),0) FROM ink_demand_allocation WHERE ledger_id=? AND status=?",BigDecimal.class,ledgerId,InkDemandCommands.AllocationStatus.POSTED.name());}
    public Map<String,Object> order(long id) {
        var rows=jdbc.queryForList("SELECT order_id,order_no,order_type,order_status,work_spec_version_id FROM production_order WHERE order_id=? FOR UPDATE",id);
        require(!rows.isEmpty(),"生产工单不存在");return rows.getFirst();
    }
    public Map<String,Object> request(String key) {
        var rows=jdbc.queryForList("SELECT demand_id,command_hash FROM ink_demand WHERE request_id=? FOR UPDATE",key);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public long create(InkDemandCommands.Create input,String demandNo,String sourceNo,String hash,Long specId) {
        if (input.sourceRoundNo()!=null || input.sourceProcessId()!=null) {
            jdbc.update("INSERT INTO ink_demand(demand_no,source_type,source_id,source_no,nature,status,request_id,command_hash,spec_version_id,remark,create_by,update_by,create_time,update_time,source_round_no,source_process_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,NOW(3),NOW(3),?,?)",
                    demandNo,input.sourceType().name(),input.sourceId(),sourceNo,input.nature().name(),InkDemandCommands.Status.OPEN.name(),input.requestId(),hash,specId,input.remark(),actor(),actor(),input.sourceRoundNo(),input.sourceProcessId());
        } else {
            jdbc.update("INSERT INTO ink_demand(demand_no,source_type,source_id,source_no,nature,status,request_id,command_hash,spec_version_id,remark,create_by,update_by,create_time,update_time) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,NOW(3),NOW(3))",
                    demandNo,input.sourceType().name(),input.sourceId(),sourceNo,input.nature().name(),InkDemandCommands.Status.OPEN.name(),input.requestId(),hash,specId,input.remark(),actor(),actor());
        }
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
    }
    public void line(long id,String color,BigDecimal grams) {jdbc.update("INSERT INTO ink_demand_line(demand_id,color_no,demand_grams) VALUES(?,?,?)",id,color,grams);}
    public List<Map<String,Object>> reservations(long batch) {
        return jdbc.queryForList("SELECT reservation_id,line_id,grams,used_grams FROM ink_demand_reservation WHERE batch_id=? AND status=? ORDER BY reservation_id FOR UPDATE",batch,InkDemandCommands.ReservationStatus.ACTIVE.name());
    }
    public Map<String,Object> reservationRequest(String key) {
        var rows=jdbc.queryForList("SELECT line_id,batch_id,grams FROM ink_demand_reservation WHERE request_id=? FOR UPDATE",key);return rows.isEmpty()?null:rows.getFirst();
    }
    public void reserve(long line,InkDemandCommands.Reserve input) {
        jdbc.update("INSERT INTO ink_demand_reservation(line_id,batch_id,grams,used_grams,status,request_id,create_by,create_time) VALUES(?,?,?,0,?,?,?,NOW(3))",line,input.batchId(),input.grams(),InkDemandCommands.ReservationStatus.ACTIVE.name(),input.requestId(),actor());
    }
    public void useReservations(long line,long batch,BigDecimal grams) {
        for(var row:reservations(batch)) {
            if(number(row,"line_id")!=line || grams.signum()<=0)continue;
            BigDecimal used=decimal(row,"used_grams"),amount=grams.min(decimal(row,"grams").subtract(used));
            used=used.add(amount);grams=grams.subtract(amount);
            jdbc.update("UPDATE ink_demand_reservation SET used_grams=?,status=?,release_time=CASE WHEN ?=? THEN NOW(3) ELSE release_time END WHERE reservation_id=?",used,
                    used.compareTo(decimal(row,"grams"))==0?InkDemandCommands.ReservationStatus.USED.name():InkDemandCommands.ReservationStatus.ACTIVE.name(),used,decimal(row,"grams"),row.get("reservation_id"));
        }
    }
    public Map<String,Object> allocationRequest(String key) {
        var rows=jdbc.queryForList("SELECT allocation_id,line_id,batch_id,ledger_id,grams FROM ink_demand_allocation WHERE request_id=? FOR UPDATE",key);return rows.isEmpty()?null:rows.getFirst();
    }
    public long allocate(long line,long batch,Long ledger,BigDecimal grams,String key) {
        jdbc.update("INSERT INTO ink_demand_allocation(line_id,batch_id,ledger_id,grams,status,request_id,create_by,create_time) VALUES(?,?,?,?,?,?,?,NOW(3))",line,batch,ledger,grams,ledger==null?InkDemandCommands.AllocationStatus.PLANNED.name():InkDemandCommands.AllocationStatus.POSTED.name(),key,actor());
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
    }
    public void post(long allocation,long ledger) {jdbc.update("UPDATE ink_demand_allocation SET ledger_id=?,status=?,posted_time=NOW(3) WHERE allocation_id=? AND status=?",ledger,InkDemandCommands.AllocationStatus.POSTED.name(),allocation,InkDemandCommands.AllocationStatus.PLANNED.name());}
    /** 聚合内按行FK加载并固定需求ID锁序，避免两罐入库同时锁多单时逆序。 */
    public List<Map<String,Object>> pending(long batch) {return jdbc.queryForList("SELECT a.allocation_id,a.line_id,a.grams FROM ink_demand_allocation a JOIN ink_demand_line l ON l.line_id=a.line_id WHERE a.batch_id=? AND a.status=? ORDER BY l.demand_id,a.allocation_id",batch,InkDemandCommands.AllocationStatus.PLANNED.name());}
    /** 调配单撤销/报废：只释放该批次未领用的 PLANNED 分配（不碰 POSTED）；重复调用幂等。 */
    public int releasePlanned(long batch) {
        return jdbc.update("UPDATE ink_demand_allocation SET status=? WHERE batch_id=? AND status=?",InkDemandCommands.AllocationStatus.RELEASED.name(),batch,InkDemandCommands.AllocationStatus.PLANNED.name());
    }
    public void status(long demand,InkDemandCommands.Status status) {jdbc.update("UPDATE ink_demand SET status=?,update_by=?,update_time=NOW(3) WHERE demand_id=? AND status<>?",status.name(),actor(),demand,InkDemandCommands.Status.CLOSED.name());}
    public void close(long demand,String reason,String actor) {
        jdbc.update("UPDATE ink_demand SET status=?,close_reason=?,update_by=?,update_time=NOW(3) WHERE demand_id=? AND status<>?",InkDemandCommands.Status.CLOSED.name(),reason,actor,demand,InkDemandCommands.Status.CLOSED.name());
        var ids=jdbc.queryForList("SELECT line_id FROM ink_demand_line WHERE demand_id=?",Long.class,demand);
        for(Long id:ids)jdbc.update("UPDATE ink_demand_reservation SET status=?,release_reason=?,release_time=NOW(3) WHERE line_id=? AND status=?",InkDemandCommands.ReservationStatus.RELEASED.name(),reason,id,InkDemandCommands.ReservationStatus.ACTIVE.name());
    }
    public void closeOrder(long order) {
        var ids=jdbc.queryForList("SELECT demand_id FROM ink_demand WHERE source_type=? AND source_id=? AND status<>? ORDER BY demand_id FOR UPDATE",Long.class,InkDemandCommands.Source.PRODUCTION_ORDER.name(),order,InkDemandCommands.Status.CLOSED.name());
        ids.forEach(id->close(id,"生产工单取消，自动关闭并释放预占","system"));
    }
    /** 打样轮次完成/重置或样品单作废：关闭对应打样消耗需求并释放未使用预占。roundNo为空时不限轮次。 */
    public void closeSample(long sampleOrderId,Integer roundNo,String reason) {
        var args=new ArrayList<Object>(List.of(InkDemandCommands.Source.ENGINEERING_SAMPLE.name(),sampleOrderId,InkDemandCommands.Status.CLOSED.name()));
        String sql="SELECT demand_id FROM ink_demand WHERE source_type=? AND source_id=? AND status<>?";
        if(roundNo!=null){sql+=" AND source_round_no=?";args.add(roundNo);}
        sql+=" ORDER BY demand_id FOR UPDATE";
        var ids=jdbc.queryForList(sql,Long.class,args.toArray());
        ids.forEach(id->close(id,reason==null||reason.isBlank()?"打样来源关闭，自动释放预占":reason,"system"));
    }

    // ===== 009：合并调墨 / 领用回填 =====
    /** 按需求ID升序加锁：合并、回填、关闭共用固定锁序，避免多单交叉死锁。 */
    public List<Map<String,Object>> lockHeads(List<Long> ids) {
        if(ids==null||ids.isEmpty())return List.of();
        var sorted=ids.stream().filter(Objects::nonNull).distinct().sorted().toList();
        return jdbc.queryForList("SELECT demand_id,demand_no,source_type,source_id,source_no,nature,status FROM ink_demand WHERE demand_id IN ("+marks(sorted.size())+") ORDER BY demand_id FOR UPDATE",sorted.toArray());
    }
    /** 工单下的消耗需求头（含已关闭，用于“关闭后拒绝领用”）；按ID升序加锁。 */
    public List<Map<String,Object>> orderConsumeDemands(long orderId) {
        return jdbc.queryForList("SELECT demand_id,demand_no,status FROM ink_demand WHERE source_type=? AND source_id=? AND nature=? ORDER BY demand_id FOR UPDATE",InkDemandCommands.Source.PRODUCTION_ORDER.name(),orderId,InkDemandCommands.Nature.CONSUME.name());
    }
    public List<Map<String,Object>> lines(long demandId,String color) {
        return jdbc.queryForList("SELECT line_id,demand_id,color_no,demand_grams FROM ink_demand_line WHERE demand_id=? AND color_no=? ORDER BY line_id",demandId,color);
    }
    /** 幂等回放：request_id 前缀即 009 的合并键（key:lineId），前缀可走 uk_ink_allocation_request 索引。 */
    public Long mixBatch(String key) {
        var rows=jdbc.queryForList("SELECT batch_id FROM ink_demand_allocation WHERE request_id LIKE ? ORDER BY allocation_id LIMIT 1",Long.class,key+":%");
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 回放内容校验：同一合并键必须对应同一批需求行，防止请求标识复用造成错误履约。 */
    public List<Long> mixLines(String key) {
        return jdbc.queryForList("SELECT line_id FROM ink_demand_allocation WHERE request_id LIKE ? ORDER BY allocation_id",Long.class,key+":%");
    }
    public List<Map<String,Object>> plannedAllocations(long line,long batch) {
        return jdbc.queryForList("SELECT allocation_id,grams FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status=? ORDER BY allocation_id FOR UPDATE",line,batch,InkDemandCommands.AllocationStatus.PLANNED.name());
    }
    /** 领用回填按实际领用量削减计划量：计划是履约安排，不进入账本，故可缩量；已过账分配不可改。 */
    public void shrinkPlanned(long allocation,BigDecimal grams) {
        jdbc.update("UPDATE ink_demand_allocation SET grams=grams-? WHERE allocation_id=? AND status=? AND grams>?",grams,allocation,InkDemandCommands.AllocationStatus.PLANNED.name(),grams);
    }
    public void releaseReservations(long line,String reason) {
        jdbc.update("UPDATE ink_demand_reservation SET status=?,release_reason=?,release_time=NOW(3) WHERE line_id=? AND status=?",InkDemandCommands.ReservationStatus.RELEASED.name(),reason,line,InkDemandCommands.ReservationStatus.ACTIVE.name());
    }
    public static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    public static BigDecimal decimal(Map<String,Object> row,String key){return new BigDecimal(Objects.toString(row.get(key),"0"));}
    public static void require(boolean condition,String message){if(!condition)throw new BusinessException(message);}
    private static String marks(int count){return String.join(",",Collections.nCopies(count,"?"));}
    private String actor(){String actor=SecurityUtils.getUsername();require(actor!=null&&!actor.isBlank(),"无法确认操作人");return actor;}
}
