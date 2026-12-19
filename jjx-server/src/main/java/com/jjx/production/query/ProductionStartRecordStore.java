package com.jjx.production.query;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.ProductionStartDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.domain.entity.ProductionTraceLog;
import com.jjx.production.domain.vo.TraceEventVO;
import com.jjx.production.mapper.ProductionTraceLogMapper;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 复用既有开工事实附记。单表写/读，无JOIN；读按idx_order_id限单工单，首次开工后不覆盖。 */
@Repository
@RequiredArgsConstructor
public class ProductionStartRecordStore {
    private final ProductionTraceLogMapper records;
    private final ObjectMapper json;
    public void save(ProductionOrder order, ProductionStartDTO command) {
        var record = new ProductionTraceLog();
        record.setTraceType("ORDER"); record.setTraceCode(order.getOrderNo());
        record.setOrderId(order.getOrderId()); record.setProductId(order.getProductId());
        record.setOperation("start"); record.setOperateTime(order.getActualStartTime());
        record.setOperator(SecurityUtils.getDisplayName()); record.setCreateBy(SecurityUtils.getUsername());
        record.setCreateTime(order.getActualStartTime());
        try { record.setDetail(json.writeValueAsString(command)); }
        catch (JsonProcessingException error) { throw new BusinessException("开工备注序列化失败"); }
        if (records.insert(record) != 1) throw new BusinessException("保存开工履历失败");
    }
    public void enrich(ProductionOrder order, TraceEventVO event) {
        var record = records.selectOne(Wrappers.<ProductionTraceLog>lambdaQuery()
            .eq(ProductionTraceLog::getOrderId, order.getOrderId())
            .eq(ProductionTraceLog::getOperation, "start")
            .orderByAsc(ProductionTraceLog::getOperateTime).orderByAsc(ProductionTraceLog::getTraceId).last("LIMIT 1"));
        if (record == null) return; // 历史工单不推断备注或操作人。
        event.setActorName(record.getOperator());
        if (record.getDetail() == null || record.getDetail().isBlank()) return;
        try {
            var detail = json.readTree(record.getDetail());
            if (detail == null) return;
            event.setDescription(detail.path("remark").asText(""));
            var ids = new ArrayList<Long>();
            for (var id : detail.path("attachmentRefIds")) if (id.isIntegralNumber() && id.asLong() > 0) ids.add(id.asLong());
            event.setAttachmentRefIds(ids);
        } catch (JsonProcessingException error) { throw new BusinessException("开工履历内容格式错误"); }
    }
}
