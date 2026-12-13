package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.jjx.common.exception.BusinessException;
import java.util.*;

/** 复用字典聚合的锁与维护读模型，不创建第二张色号表。 */
@Repository
@RequiredArgsConstructor
public class ColorArchiveRepository {
    private final JdbcTemplate jdbc;
    public void lock() {
        if(jdbc.queryForList("SELECT dict_id FROM sys_dict WHERE dict_code=? AND deleted=0 AND tenant_id=1 FOR UPDATE",ColorCode.DICTIONARY).isEmpty())
            throw new BusinessException("色号字典尚未建立");
    }
    public List<Map<String,Object>> items() {
        return jdbc.queryForList("SELECT item_id AS id,item_key AS itemKey,item_value AS code,label,remark AS colorGroup,is_active AS active,ext_data AS extData,sort_order AS sortOrder FROM sys_dict_item WHERE dict_code=? AND deleted=0 AND tenant_id=1 ORDER BY sort_order,item_id",ColorCode.DICTIONARY);
    }
}
