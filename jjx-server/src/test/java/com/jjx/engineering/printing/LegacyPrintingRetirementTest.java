package com.jjx.engineering.printing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.*;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.production.printing.kit.*;
import com.jjx.system.service.AttachmentSourcePolicy;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LegacyPrintingRetirementTest {
    @Test void internalLegacyReadsAndWritesFailBeforeTouchingDatabase() {
        var controllers=List.of(new ArtworkController(),new FilmLayoutController(),new FilmRequestController(),new com.jjx.engineering.printing.screen.ScreenPlatePatternController(),new com.jjx.product.controller.FilmCreationController());
        for(var controller:controllers)for(var method:controller.getClass().getDeclaredMethods()) {
            assertEquals(0,method.getParameterCount());
            var error=assertThrows(java.lang.reflect.InvocationTargetException.class,()->method.invoke(controller));
            assertInstanceOf(BusinessException.class,error.getCause());
            assertEquals(410,((BusinessException)error.getCause()).getCode());
        }
    }
    @Test void retiredSourcesDenyReadWithoutRemovingNewAttachmentSourceKeys() {
        var db=mock(JdbcTemplate.class);var policy=new AttachmentSourcePolicy(db);
        assertTrue(AttachmentSourcePolicy.knownSourceTypes().containsAll(Set.of("print_film","film-style")));
        assertThrows(BusinessException.class,()->policy.checkProduct("print_artwork_version",1L,1L));
        verifyNoInteractions(db);
    }
    @Test void historicalVersionKitIsUnverifiedAndCannotStartAfterRetirement() {
        var db=mock(JdbcTemplate.class);var json=new ObjectMapper();
        when(db.queryForList(contains("FROM production_order"),eq(601L))).thenReturn(List.of(Map.of("orderId",601L,"orderNo","WO","productId",1L,"specVersionId",801L)));
        when(db.queryForList(contains("FROM product_work_spec_item"),eq(801L))).thenReturn(List.of(Map.of("snapshot_json","{\"printingItems\":[{\"routingItemId\":901,\"artworkVersionId\":12,\"requirements\":{}}]}")));
        var screens=mock(ScreenService.class);
        var kit=new PrintKitService(db,json,screens,mock(com.jjx.inventory.service.InventoryAlertService.class),mock(com.jjx.event.EventPublisher.class));
        org.springframework.test.util.ReflectionTestUtils.setField(kit,"dieUsageWarnings",mock(com.jjx.production.printing.kit.DieUsageWarningQuery.class));
        var result=kit.orderKit(601);assertEquals(false,result.get("verified"));assertEquals("RETIRED",result.get("bindingModel"));assertEquals(false,result.get("ok"));
        var guard=new PrintKitGuard(kit);
        assertDoesNotThrow(()->guard.requireReadyForStart(601));
        assertTrue(guard.warningsForStart(601).stream().anyMatch(message->message.contains("退役")));
        verifyNoInteractions(screens);
    }
    @Test void oldOverdueNoticeIsSuppressedWithoutSql() {
        var db=mock(JdbcTemplate.class);var guard=new FilmRequestReminderGuard(db);
        assertTrue(guard.supports("printing.film.overdue"));
        assertFalse(guard.refresh(new HashMap<>(Map.of("date","2026-12-03","requestIds",List.of(1L)))));
        verifyNoInteractions(db);
    }

    @Test void attachmentDeletionUsesNewHardReferenceProtection() {
        var db=mock(JdbcTemplate.class);
        var query=mock(com.jjx.engineering.printing.film.FilmEngineeringQuery.class);
        var access=new com.jjx.system.service.AttachmentAccessService(mock(AttachmentSourcePolicy.class),mock(com.jjx.system.mapper.SysAttachmentRefMapper.class),db);
        org.springframework.test.util.ReflectionTestUtils.setField(access,"filmQuery",query);
        var file=new com.jjx.system.domain.entity.SysAttachment();file.setId(348L);
        when(query.protectsAttachment(348L)).thenReturn(true);
        assertTrue(access.protectedFile(file));assertThrows(BusinessException.class,()->access.checkUnlink(file));
        verifyNoInteractions(db);
    }

    @Test void publicationPreservesNewFrozenIdentityAndStillRequiresStableRowId() {
        var db=mock(JdbcTemplate.class);var json=new ObjectMapper();
        var service=new com.jjx.product.service.WorkSpecDocsetSnapshotService(null,null,null,null,null,db,json,null);
        var bindings=new com.jjx.engineering.printing.film.FilmEngineeringService(null,null,json);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmBindings",bindings);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"screenService",new ScreenService(null,json));
        var routing=json.createObjectNode().put("routingId",7).put("approveStatus",com.jjx.common.enums.ApproveStatusEnum.APPROVED.getValue());
        var row=routing.putArray("items").addObject().put("itemId",901).put("majorCategory","PRINT").put("filmId",10);
        row.put("filmStyleJson","{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"FL10\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"正面\",\"inkColor\":\"RED\"}]}");
        com.fasterxml.jackson.databind.JsonNode frozen=org.springframework.test.util.ReflectionTestUtils.invokeMethod(service,"freezePrinting",routing);
        assertNotNull(frozen);assertEquals(10,frozen.get(0).path("filmId").asInt());assertFalse(frozen.get(0).has("artworkVersionId"));
        row.remove("itemId");
        assertThrows(BusinessException.class,()->org.springframework.test.util.ReflectionTestUtils.invokeMethod(service,"freezePrinting",routing));
        row.put("itemId",901);row.remove("filmId");row.put("artworkVersionId",12);
        assertThrows(BusinessException.class,()->org.springframework.test.util.ReflectionTestUtils.invokeMethod(service,"freezePrinting",routing));
        verifyNoInteractions(db);
    }
}
