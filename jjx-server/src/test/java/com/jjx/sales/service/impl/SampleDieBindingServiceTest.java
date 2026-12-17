package com.jjx.sales.service.impl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.query.EngineeringDieModelQuery;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import com.jjx.sales.sampleengineering.SampleDieBindingService;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SampleDieBindingServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final EngineeringDieUsageRepository dies=mock(EngineeringDieUsageRepository.class);
    final EngineeringDieModelQuery models=mock(EngineeringDieModelQuery.class);
    final SampleDieBindingService service=new SampleDieBindingService(dies,models,json);
    final String request="{\"mode\":\"DIE\",\"dieId\":8,\"dieNo\":\"伪造编号\"}";
    void archive(DieStatus status) { when(dies.lockDie(8)).thenReturn(new EngineeringDieUsageRepository.Die(8,"DM-8","外形","冲切","", "V1","A1",status,1)); }
    @Test void enabledMatchingArchiveCapturesServerValuesAndFreezesActualFact() throws Exception {
        archive(DieStatus.AVAILABLE); when(models.byProduct(20)).thenReturn(List.of(Map.of("resourceId",8L)));
        String planned=service.capture(request,20L); assertEquals("DM-8",json.readTree(planned).path("dieNo").asText());
        String fact=service.execution(planned,request,20L,null,"tester");
        assertEquals("DM-8",json.readTree(fact).path("actualDie").path("dieNo").asText());
        reset(dies,models); assertEquals(fact,service.execution(planned,null,20L,fact,"other")); verifyNoInteractions(dies,models);
        assertThrows(BusinessException.class,()->service.execution(planned,"{\"mode\":\"NONE\"}",20L,fact,"other"));
    }
    @Test void disabledArchiveRejectedForNewReferenceButExistingHistoryRemainsReadable() {
        archive(DieStatus.STOPPED); assertThrows(BusinessException.class,()->service.capture(request,20L));
        reset(dies,models); assertEquals(request,service.plan(request,request,20L)); verifyNoInteractions(dies,models);
    }
    @Test void incompatibleModelIsRejected() { archive(DieStatus.AVAILABLE); when(models.byProduct(20)).thenReturn(List.of(Map.of("resourceId",9L))); assertThrows(BusinessException.class,()->service.capture(request,20L)); }
    @Test void explicitManualProcessDoesNotRequireArchiveAndLegacyIsNotInferred() throws Exception {
        assertEquals("NONE",json.readTree(service.capture("{\"mode\":\"NONE\"}",null)).path("mode").asText());
        assertNull(service.execution(null,null,null,null,"tester"));
        assertThrows(BusinessException.class,()->service.execution(request,null,20L,null,"tester")); verifyNoInteractions(dies,models);
    }
}
