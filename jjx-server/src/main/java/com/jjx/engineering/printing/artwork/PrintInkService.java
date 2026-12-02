package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 油墨引用的持久化校验入口；文字是当时的快照，不能随当前物料名称重算。 */
@Service
@RequiredArgsConstructor
public class PrintInkService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public void validate(JsonNode value) {
        validateMetadata(value);
        JsonNode id=value.get("inkMaterialId");
        if(id==null || id.isNull()) return;
        Integer count=jdbc.queryForObject("""
            SELECT COUNT(*) FROM inventory_material m
            JOIN inventory_material_category c ON c.category_id=m.category_id
            WHERE m.material_id=? AND m.status=? AND c.status=?
              AND (c.category_code='RAW_INK' OR c.category_path LIKE '%/RAW_INK/%')
            """,Integer.class,id.asLong(),StatusEnum.NORMAL.getCode(),StatusEnum.NORMAL.getCode());
        if(count==null || count!=1) throw new BusinessException("所选油墨物料不存在、已停用或不属于油墨分类");
    }

    /** 路线中的旧引用只作为历史元数据；当前可用性由色号与油墨罐核验。 */
    private void validateMetadata(JsonNode value) {
        JsonNode text=value.get("inkNo"), id=value.get("inkMaterialId");
        if(text!=null && !text.isNull() && (!text.isTextual() || text.asText().length()>300))
            throw new BusinessException("油墨名称须为300字以内文本");
        if(id==null || id.isNull()) return;
        if(!id.isIntegralNumber() || !id.canConvertToLong() || id.asLong()<=0 || text==null || text.asText().isBlank())
            throw new BusinessException("油墨物料引用无效，请重新选择或改为手输");
    }

    public void validateParams(String raw) {
        if(raw==null || raw.isBlank()) return;
        try {
            JsonNode value=json.readTree(raw);
            if(!value.isObject()) throw new BusinessException("印刷工序参数须为对象");
            validateMetadata(value);
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new BusinessException("印刷工序参数格式无效");
        }
    }
}
