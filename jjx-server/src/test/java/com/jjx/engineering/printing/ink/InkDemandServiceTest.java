package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.mapper.SysNumberSequenceMapper;
import com.jjx.system.service.SysConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 需求单号（dev-20261213-022）：INK-DEMAND-yyMM-####，存量按最大号+1 兜底。 */
class InkDemandServiceTest {
    final InkDemandRepository repository=mock(InkDemandRepository.class);
    final InkDemandQuery query=mock(InkDemandQuery.class);
    final InkLedgerQuery balances=mock(InkLedgerQuery.class);
    final InkLedgerRepository ledger=mock(InkLedgerRepository.class);
    final InkBatchService batchService=mock(InkBatchService.class);
    final RedisSequenceService sequences=mock(RedisSequenceService.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final ObjectMapper json=new ObjectMapper();
    final InkDemandService service=new InkDemandService(repository,query,balances,ledger,batchService,sequences,jdbc,json);

    @Test void demandNoComesFromBusinessNumberSequenceAfterExistingFloor() {
        String prefix="INK-DEMAND-"+LocalDate.now().format(DateTimeFormatter.ofPattern("yyMM"))+"-";
        when(query.nextDemandSequenceFloor(prefix)).thenReturn(8L);
        when(sequences.generateBusinessNumberByType(anyString(),anyString(),anyString(),anyInt(),anyLong())).thenReturn("INK-DEMAND-2612-0008");
        assertEquals("INK-DEMAND-2612-0008",service.nextDemandNo());
        verify(sequences).generateBusinessNumberByType("INK_DEMAND","INK-DEMAND-","yyMM'-'",4,8L);
    }

    /** 用真实 RedisSequenceService 校验格式：INK-DEMAND- + yyMM + '-' + 4 位月流水。 */
    @Test void demandNoFormatIsReadableBusinessNumber() {
        SysConfigService config=mock(SysConfigService.class);
        when(config.getValue(anyString())).thenReturn(null);
        SysNumberSequenceMapper mapper=mock(SysNumberSequenceMapper.class);
        when(mapper.selectCurrentForUpdate(anyString(),anyString())).thenReturn(1L);
        @SuppressWarnings("unchecked")
        RedisTemplate<String,Object> redis=mock(RedisTemplate.class);
        RedisSequenceService realSequences=new RedisSequenceService(redis,config,new ObjectMapper(),mapper,mock(ApplicationEventPublisher.class));
        InkDemandService withRealSequence=new InkDemandService(repository,query,balances,ledger,batchService,realSequences,jdbc,json);
        when(query.nextDemandSequenceFloor(anyString())).thenReturn(0L);

        String demandNo=withRealSequence.nextDemandNo();
        String period=LocalDate.now().format(DateTimeFormatter.ofPattern("yyMM"));
        assertEquals("INK-DEMAND-"+period+"-0001",demandNo);
        assertTrue(demandNo.matches("INK-DEMAND-\\d{4}-\\d{4}"),demandNo);
        assertEquals(20,demandNo.length());
        verify(mapper).advance("INK_DEMAND",LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE),1L);
    }
}
