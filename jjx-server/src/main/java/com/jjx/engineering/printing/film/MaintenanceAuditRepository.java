package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 维护履历聚合：幂等键唯一，批次键可重复并有索引；均在业务事务内写入。 */
@Repository
@RequiredArgsConstructor
public class MaintenanceAuditRepository {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final JdbcTemplate jdbc;

    void lifecycleEvent(long id,String action,Map<String,Object> before,Map<String,Object> after,String reason,String user,String batchId){
        jdbc.update("INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,description,operator,batch_request_id,result_snapshot) VALUES('FILM_COPY',?,?,?,?,?,?,?,?)",id,action,before.get("status"),after.get("status"),reason,user,batchId,json(Map.of("before",before,"after",after)));
    }
    void lifecycleReceipt(long id,String action,String user,String requestId,String hash,Map<String,Object> result){
        lifecycleReceipt("FILM_REQUEST",id,action,user,requestId,hash,result);
    }
    void lifecycleReceipt(String resourceType,long id,String action,String user,String requestId,String hash,Map<String,Object> result){
        try {jdbc.update("INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,description,operator,request_id,request_hash,batch_request_id,result_snapshot) VALUES(?,?,?,?,?,?,?,?,?)",resourceType,id,action,"菲林片生命周期操作",user,requestId,hash,requestId,json(result));}
        catch(DuplicateKeyException e){throw new BusinessException(409,"请求编号已被其它操作占用");}
    }

    public record Receipt(String hash, Map<String, Object> result) {}

    Receipt receipt(String requestId) {
        var rows =
                jdbc.queryForList(
                        "SELECT request_hash,result_snapshot FROM engineering_resource_maintenance"
                            + " WHERE request_id=?",
                        requestId);
        if (rows.isEmpty()) return null;
        try {
            var result =
                    JSON.convertValue(
                            DisableImpactSupport.parse(rows.getFirst().get("result_snapshot")),
                            new TypeReference<Map<String, Object>>() {});
            if (result == null) throw new IllegalStateException("empty receipt");
            return new Receipt(Objects.toString(rows.getFirst().get("request_hash"), ""), result);
        } catch (Exception e) {
            throw new BusinessException("停用回执损坏，请联系管理员");
        }
    }

    void object(
            String type,
            long id,
            String action,
            Map<String, Object> before,
            Map<String, Object> after,
            String reason,
            String user,
            String batchId) {
        jdbc.update(
                """
INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,description,operator,batch_request_id,result_snapshot)
VALUES(?,?,?,?,?,?,?)
""",
                type,
                id,
                action,
                reason,
                user,
                batchId,
                json(Map.of("before", before, "after", after)));
    }

    void complete(
            DisableImpactCoordinator.Source source,
            String reason,
            String user,
            String requestId,
            String hash,
            Map<String, Object> result) {
        try {
            jdbc.update(
                    """
INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
    description,operator,request_id,request_hash,batch_request_id,result_snapshot)
VALUES(?,?,'DISABLE',?,'DISABLED',?,?,?,?,?,?)
""",
                    source.type(),
                    source.id(),
                    source.status(),
                    reason,
                    user,
                    requestId,
                    hash,
                    requestId,
                    json(result));
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "请求编号已被占用，请刷新后重试");
        }
    }

    static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException("维护履历序列化失败");
        }
    }
}
