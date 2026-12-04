package com.jjx.engineering.service;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.repository.EngineeringDieModelRepository;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class DieRegisterImportServiceTest {
    @Test void unknownProductDoesNotAbortAndNumberIsGeneratedPerGroup() {
        var repo=mock(EngineeringDieModelRepository.class);var service=new DieRegisterImportService(repo);
        var plan=new DieRegisterPlanner().plan(List.of(new DieRegisterPlanner.Row(2,"AD-001","刀模",null,null,null,null,null)));
        when(repo.guardCounts()).thenReturn(Map.of("dies",0,"relations",0),Map.of("dies",1,"relations",1));
        when(repo.productIds(any())).thenReturn(Map.of());when(repo.insert(anyString(),any(),anyString())).thenReturn(88L);
        var result=service.apply(plan,false,"Codex");assertEquals(1,result.get("unmatchedModels"));
        verify(repo).insert(eq("DM-000001"),any(),eq("Codex"));verify(repo).link(88L,"AD-001",null,null,"Codex");
    }
    @Test void emptyPlanNeverDeletesOldData() {
        var repo=mock(EngineeringDieModelRepository.class);var service=new DieRegisterImportService(repo);
        assertThrows(BusinessException.class,()->service.apply(new DieRegisterPlanner().plan(List.of()),true,"Codex"));verifyNoInteractions(repo);
    }
    @Test void repeatedUploadIsRejectedBeforeInserts() {
        var repo=mock(EngineeringDieModelRepository.class);var service=new DieRegisterImportService(repo);
        var plan=new DieRegisterPlanner().plan(List.of(new DieRegisterPlanner.Row(2,"AD-001","刀模",null,null,null,null,null)));
        when(repo.guardCounts()).thenReturn(Map.of("dies",3));assertThrows(BusinessException.class,()->service.apply(plan,false,"Codex"));verify(repo,never()).clearOld();
    }
}
