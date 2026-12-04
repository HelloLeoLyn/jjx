package com.jjx.engineering.printing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 印刷编号序列的持久化入口：与调用方业务事务共用主键行锁。 */
@Repository
@RequiredArgsConstructor
public class PrintingNumberRepository {
    private final JdbcTemplate jdbc;
    public long nextValue(String key) {
        jdbc.update("""
            INSERT INTO sys_number_sequence(sequence_key,period_key,current_value,create_time,update_time)
            VALUES(?,'',1,NOW(),NOW()) ON DUPLICATE KEY UPDATE current_value=current_value+1,update_time=NOW()
            """,key);
        return jdbc.queryForObject("SELECT current_value FROM sys_number_sequence WHERE sequence_key=? AND period_key='' FOR UPDATE",Long.class,key);
    }
}
