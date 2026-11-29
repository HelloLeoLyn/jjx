package com.jjx.event;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.kanban.enums.KanbanTaskStatusEnum;
import com.jjx.notification.domain.dto.NotificationCreateDTO;
import com.jjx.notification.service.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import java.util.*;

/** 印刷事件的可靠投递适配器；复用事件配置、站内信及业务待办，回执使用现有工程作业履历。 */
@Slf4j
@Service
public class PrintingEventDelivery {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final NotificationService notifications;
    private final TransactionTemplate fresh;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private List<PrintingNoticeGuard> guards=List.of();
    public PrintingEventDelivery(JdbcTemplate db,ObjectMapper json,NotificationService notifications,PlatformTransactionManager manager) {
        this.db=db;this.json=json;this.notifications=notifications;
        fresh=new TransactionTemplate(manager);fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 与业务同事务登记；相同事件周期保留第一次载荷。提交后只尝试投递，不让失败回滚主业务。 */
    public long queue(String eventCode,long bizId,String cycle,Map<String,Object> payload) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("通知登记必须处于业务事务内");
        if(eventCode==null || !eventCode.startsWith("printing.") || cycle==null || bizId<=0) throw new BusinessException("印刷通知缺少确定事件或业务身份");
        var data=new LinkedHashMap<String,Object>();
        var snapshot=new LinkedHashMap<String,Object>(payload);snapshot.put("bizId",bizId);
        data.put("eventCode",eventCode);data.put("payload",snapshot);data.put("done",false);data.put("cancelled",false);data.put("delivered",List.of());
        String key="pn:"+Sha256Utils.ofText(eventCode+":"+bizId+":"+cycle).substring(0,60);
        db.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,request_id,request_hash,result_snapshot,description)
            VALUES('PRINT_NOTICE',?,'delivery',?,?,?,'印刷事件投递履历') ON DUPLICATE KEY UPDATE maintenance_id=maintenance_id
            """,bizId,key,Sha256Utils.ofText(encode(data)),encode(data));
        long id=db.queryForObject("SELECT maintenance_id FROM engineering_resource_maintenance WHERE request_id=?",Long.class,key);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){@Override public void afterCommit(){
            try{deliver(id);}catch(Exception error){log.error("业务已提交，印刷通知等待补发 id={}",id,error);}
        }});
        return id;
    }

    public Map<String,Object> deliver(long id) {
        try {
            var receivers=fresh.execute(status->{
                var data=locked(id);
                if(finished(data)) return List.<Long>of();
                if(!stillValid(data)){save(id,data);return List.<Long>of();}
                var config=config(data);
                List<Long> targets=longs(data.get("receivers"));
                if(!data.containsKey("receivers")) {
                    targets=receivers(config,payload(data));
                    var trigger=payload(data).get("triggerUserId");
                    Object exclusion=config.get("exclude_trigger");
                    if((Boolean.TRUE.equals(exclusion) || exclusion instanceof Number n && n.intValue()==1) && trigger!=null) {
                        long triggerId=Long.parseLong(trigger.toString());boolean onlySelf=targets.size()==1 && targets.contains(triggerId);
                        targets=targets.stream().filter(user->user!=triggerId).toList();
                        if(onlySelf){data.put("done",true);data.put("skippedSelf",true);save(id,data);return List.<Long>of();}
                    }
                    if(targets.isEmpty()) throw new BusinessException("未找到有效接收人；请检查事件角色、责任人及账号状态");
                    data.put("receivers",targets);save(id,data);
                }
                return targets;
            });
            for(long receiver:receivers) {
                try {
                    fresh.executeWithoutResult(status->{
                        var data=locked(id);if(finished(data)) return;
                        if(!stillValid(data)){save(id,data);return;}
                        var sent=new LinkedHashSet<>(longs(data.get("delivered")));if(sent.contains(receiver)) return;
                        var config=config(data);var body=payload(data);
                        var users=db.queryForList("SELECT user_name,nick_name FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'",receiver);
                        if(users.isEmpty()) throw new BusinessException("接收人账号不存在或已停用："+receiver);
                        String name=Objects.toString(users.getFirst().get("nick_name"),Objects.toString(users.getFirst().get("user_name"),""));
                        String type=Objects.toString(config.get("event_type"),"notification");
                        String title=render(config.get("title"),body),content=render(config.get("content"),body);
                        if(title.isBlank() || title.length()>200) throw new BusinessException("通知标题为空或超过200字");
                        if("notification".equals(type) || "both".equals(type)) {
                            var dto=new NotificationCreateDTO();dto.setEventCode(data.get("eventCode").toString());dto.setBizType(dto.getEventCode());
                            dto.setBizId(body.get("bizId").toString());dto.setTitle(title);dto.setContent(content);dto.setNotificationType("system");
                            dto.setReceiverId(receiver);dto.setReceiverName(name);dto.setPriority(Objects.toString(config.get("priority"),"normal"));
                            if(body.get("triggerUserId")!=null) dto.setSenderId(Long.valueOf(body.get("triggerUserId").toString()));
                            dto.setSenderName(Objects.toString(body.get("triggerRealName"),Objects.toString(body.get("triggerUserName"),"")));
                            if(notifications.createNotification(dto)==null) throw new BusinessException("通知服务未返回投递记录");
                        }
                        if("task".equals(type) || "both".equals(type)) {
                            db.update("""
                                INSERT INTO sys_task(task_code,task_type,kanban_module,title,description,biz_type,biz_id,source_event,source_id,assignee_id,assignee_name,status,priority,create_by,create_time)
                                VALUES(?,'general',?,?,?,'printing',?,?,?,?,?,?,?, ?,NOW()) ON DUPLICATE KEY UPDATE task_id=task_id
                                ""","PNT-"+Sha256Utils.ofText(id+":"+receiver).substring(0,40),Objects.toString(config.get("kanban_module"),"biz"),title,content,
                                Long.valueOf(body.get("bizId").toString()),data.get("eventCode"),id,receiver,name,KanbanTaskStatusEnum.PENDING.getValue(),
                                Objects.toString(config.get("priority"),"normal"),Objects.toString(body.get("triggerUserName"),"印刷事件"));
                        }
                        if(!Set.of("notification","task","both").contains(type)) throw new BusinessException("事件类型未配置为通知或待办");
                        sent.add(receiver);data.put("delivered",sent);save(id,data);
                    });
                } catch(Exception error) {recordFailure(id,new BusinessException("接收人 "+receiver+"："+Objects.toString(error.getMessage(),error.getClass().getSimpleName())));}
            }
            fresh.executeWithoutResult(status->{
                var data=locked(id);if(finished(data)) return;
                var targets=longs(data.get("receivers"));
                if(!targets.isEmpty() && longs(data.get("delivered")).containsAll(targets)){data.put("done",true);data.put("error",null);save(id,data);}
            });
            markShortages(id);
        } catch(Exception error) {recordFailure(id,error);}
        return state(id);
    }

    /** 业务办结时关闭对应待办并取消尚未投递的旧周期；读取通知不触发此方法。 */
    public void complete(Collection<String> events,long bizId,String actor) {
        if(!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("通知办结必须随业务事务提交");
        for(String event:events) {
            for(var row:db.queryForList("SELECT maintenance_id,result_snapshot FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE' AND resource_id=? AND JSON_UNQUOTE(JSON_EXTRACT(result_snapshot,'$.eventCode'))=? FOR UPDATE",bizId,event)) {
                var data=decode(row.get("result_snapshot"));data.put("done",true);data.put("cancelled",true);save(((Number)row.get("maintenance_id")).longValue(),data);
            }
            db.update("UPDATE sys_task SET status=?,completed_time=NOW(),update_by=?,update_time=NOW() WHERE biz_type='printing' AND source_event=? AND biz_id=? AND status NOT IN (?,?)",
                KanbanTaskStatusEnum.COMPLETED.getValue(),actor,event,bizId,KanbanTaskStatusEnum.COMPLETED.getValue(),KanbanTaskStatusEnum.ABANDONED.getValue());
        }
    }

    public List<Map<String,Object>> list(Long bizId) {
        return bizId==null?db.queryForList("SELECT maintenance_id AS deliveryId,resource_id AS bizId,operate_time AS createdTime,result_snapshot AS delivery FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE' ORDER BY maintenance_id DESC LIMIT 200"):
            db.queryForList("SELECT maintenance_id AS deliveryId,resource_id AS bizId,operate_time AS createdTime,result_snapshot AS delivery FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE' AND resource_id=? ORDER BY maintenance_id DESC LIMIT 200",bizId);
    }
    public List<Long> configuredReceivers(String eventCode) {
        var rows=db.queryForList("SELECT * FROM sys_event_config WHERE event_code=? AND is_enabled=1",eventCode);
        return rows.isEmpty()?List.of():receivers(rows.getFirst(),Map.of());
    }
    public Map<String,Object> state(long id) {
        var rows=db.queryForList("SELECT result_snapshot FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE' AND maintenance_id=?",id);
        if(rows.isEmpty()) throw new BusinessException(404,"印刷通知投递记录不存在");
        return decode(rows.getFirst().get("result_snapshot"));
    }
    private Map<String,Object> locked(long id) {
        var rows=db.queryForList("SELECT result_snapshot FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE' AND maintenance_id=? FOR UPDATE",id);
        if(rows.isEmpty()) throw new BusinessException(404,"印刷通知投递记录不存在");
        return decode(rows.getFirst().get("result_snapshot"));
    }
    private boolean finished(Map<String,Object> data){return Boolean.TRUE.equals(data.get("done")) || Boolean.TRUE.equals(data.get("cancelled"));}
    private boolean stillValid(Map<String,Object> data) {
        var body=payload(data);boolean valid=body.get("validUntil")==null || java.time.Instant.now().isBefore(java.time.Instant.parse(body.get("validUntil").toString()));
        if(valid) for(var guard:guards) if(guard.supports(data.get("eventCode").toString()) && !guard.refresh(body)){valid=false;break;}
        if(!valid){data.put("cancelled",true);data.put("done",true);data.put("cancelReason","业务已办结或提醒已过期");}
        return valid;
    }
    private Map<String,Object> config(Map<String,Object> data) {
        var rows=db.queryForList("SELECT * FROM sys_event_config WHERE event_code=? AND is_enabled=1",data.get("eventCode"));
        if(rows.isEmpty()) throw new BusinessException("事件未配置或已禁用");
        return rows.getFirst();
    }
    private List<Long> receivers(Map<String,Object> config,Map<String,Object> body) {
        var ids=new LinkedHashSet<>(longs(body.get("receiverIds")));
        if(body.get("receiverId")!=null) ids.add(Long.valueOf(body.get("receiverId").toString()));
        if(ids.isEmpty() && !Boolean.TRUE.equals(body.get("directOnly"))) {
            var roles=longs(parse(config.get("target_role")));
            if(!roles.isEmpty()) {
                String marks=String.join(",",Collections.nCopies(roles.size(),"?"));
                ids.addAll(db.queryForList("SELECT DISTINCT ur.user_id FROM sys_user_role ur JOIN sys_user u ON u.user_id=ur.user_id WHERE ur.role_id IN ("+marks+") AND u.status='0' AND u.del_flag='0'",Long.class,roles.toArray()));
            }
        }
        return new ArrayList<>(ids);
    }
    private void markShortages(long id) {
        var data=state(id);if(!Boolean.TRUE.equals(data.get("done")) || Boolean.TRUE.equals(data.get("cancelled"))) return;
        var ids=longs(payload(data).get("shortageIds"));
        if(ids.isEmpty()) return;
        // 回执事务已提交后才触碰缺口，避免与业务的缺口→履历锁顺序相反。
        fresh.executeWithoutResult(status->{
            var args=new ArrayList<Object>();args.addAll(ids);
            db.update("UPDATE print_kit_shortage SET last_notified_at=NOW(3),update_time=NOW(3) WHERE status=0 AND last_notified_at IS NULL AND id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",args.toArray());
        });
    }
    private void recordFailure(long id,Exception error) {
        log.warn("印刷通知投递未完成，保留待补发记录 id={}",id,error);
        try {fresh.executeWithoutResult(status->{
            var data=locked(id);String message=Objects.toString(error.getMessage(),error.getClass().getSimpleName());data.put("error",message);
            var history=new ArrayList<Object>();if(data.get("failures") instanceof Collection<?> previous) history.addAll(previous);
            history.add(Map.of("time",java.time.Instant.now().toString(),"error",message));
            data.put("failures",history.size()>20?history.subList(history.size()-20,history.size()):history);save(id,data);
        });}
        catch(Exception recording){log.error("保存印刷通知失败证据出错 id={}",id,recording);}
    }
    private String render(Object template,Map<String,Object> payload) {
        var rendered=EventTemplateRenderer.renderWithMissing(Objects.toString(template,""),payload);
        if(!rendered.missingKeys().isEmpty()) throw new BusinessException("通知模板缺变量："+rendered.missingKeys());
        return rendered.rendered();
    }
    @SuppressWarnings("unchecked") private Map<String,Object> payload(Map<String,Object> data){return (Map<String,Object>)data.get("payload");}
    private List<Long> longs(Object values) {
        if(!(values instanceof Collection<?> list)) return List.of();
        return list.stream().filter(Objects::nonNull).map(v->Long.valueOf(v.toString())).filter(v->v>0).distinct().toList();
    }
    private Object parse(Object raw){try{return raw==null?List.of():json.readValue(raw.toString(),Object.class);}catch(Exception error){throw new BusinessException("通知角色配置格式异常");}}
    private Map<String,Object> decode(Object raw){try{return json.readValue(raw.toString(),new TypeReference<>(){});}catch(Exception error){throw new IllegalStateException("通知投递履历格式异常",error);}}
    private String encode(Object data){try{return json.writeValueAsString(data);}catch(Exception error){throw new IllegalStateException("通知投递载荷无法保存",error);}}
    private void save(long id,Map<String,Object> data){db.update("UPDATE engineering_resource_maintenance SET result_snapshot=? WHERE maintenance_id=? AND resource_type='PRINT_NOTICE'",encode(data),id);}
}
