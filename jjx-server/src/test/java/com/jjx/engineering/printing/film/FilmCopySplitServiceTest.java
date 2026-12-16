package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.*;

/**
 * 实物拆片用例（任务码 dev-20261209-002）：拼版片（film_id 为空）可拆；不建子档案；
 * 子片图可裁剪/上传/为空；覆盖色版不可重复并扣减母片。
 */
class FilmCopySplitServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SNAPSHOT = """
        {"model":"FILM_IMPOSITION","impositionId":7,"impositionNo":"IM-2612-0001",
         "designFileId":501,"lines":[
           {"styleId":11,"styleNo":"ST-11","name":"覆黑","colorNo":"P1","productId":1},
           {"styleId":21,"styleNo":"ST-21","name":"覆膜","colorNo":"P2","productId":2}]}
        """;

    private FilmCopyLifecycleRepository copies;
    private FilmCopyLifecycleQuery query;
    private MaintenanceAuditRepository audit;
    private ISysAttachmentService attachments;
    private FilmCopyLifecycleService service;
    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        var films = mock(FilmQuery.class);
        var filmLocks = mock(FilmStyleImpactRepository.class);
        var styleLocks = mock(StyleDeletionRepository.class);
        copies = mock(FilmCopyLifecycleRepository.class);
        query = mock(FilmCopyLifecycleQuery.class);
        var requests = mock(FilmRequestRepository.class);
        audit = mock(MaintenanceAuditRepository.class);
        var numbers = mock(RedisSequenceService.class);
        var versions = mock(FilmVersionService.class);
        attachments = mock(ISysAttachmentService.class);
        service = new FilmCopyLifecycleService(films, filmLocks, styleLocks, copies, query, requests,
                audit, numbers, versions, attachments, mock(EngineeringStorageLocationQuery.class));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        when(audit.receipt(anyString())).thenReturn(null);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("FC-2612-0100");
        when(copies.lock(9L)).thenReturn(new FilmCopyLifecycleRepository.Copy(
                9L, "FC-2612-0009", 0L, null, 7L, FilmLifecycleEnums.CopyStatus.AVAILABLE, 2,
                501L, null, 7L, SNAPSHOT, null, null, null, null, null, null, null));
        when(copies.createSplitCopy(anyString(), isNull(), eq(7L), eq(9L), any(),
                eq(FilmLifecycleEnums.CopyStatus.AVAILABLE), isNull(), eq("tester"))).thenReturn(100L);
        when(query.styleIds(9L)).thenReturn(List.of(11L, 21L), List.of(21L), List.of(21L));
        when(query.styleIds(100L)).thenReturn(List.of(11L));
        when(query.copy(100L)).thenReturn(copyRow(100L, "FC-2612-0100", "AVAILABLE", 0));
        when(query.copy(9L)).thenReturn(copyRow(9L, "FC-2612-0009", "REMAINING", 3));
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    private static Map<String, Object> copyRow(long id, String no, String status, int revision) {
        var row = new LinkedHashMap<String, Object>();
        row.put("copyId", id);
        row.put("copyNo", no);
        row.put("status", status);
        row.put("revision", revision);
        row.put("contentSnapshot", SNAPSHOT);
        row.put("filmId", 0L);
        row.put("impositionId", 7L);
        return row;
    }

    private static FilmCommands.Split split(FilmCommands.SplitChild... children) {
        return new FilmCommands.Split(List.of(children), 2, "op-split");
    }

    @Test
    void impositionCopySplitsWithoutCreatingChildFilmOrRequiringDesign() throws Exception {
        var result = service.split(9L, split(new FilmCommands.SplitChild("子片", null, null, List.of(11L))));

        assertEquals(List.of(100L), result.get("childCopyIds"));
        assertEquals("REMAINING", result.get("motherStatus"));
        var snapshot = ArgumentCaptor.forClass(Object.class);
        verify(copies).createSplitCopy(anyString(), isNull(), eq(7L), eq(9L), snapshot.capture(),
                eq(FilmLifecycleEnums.CopyStatus.AVAILABLE), isNull(), eq("tester"));
        var frozen = JSON.readTree(MaintenanceAuditRepository.json(snapshot.getValue()));
        assertEquals("SPLIT", frozen.path("origin").asText());
        assertEquals(1, frozen.path("lines").size());
        assertEquals(11, frozen.path("lines").get(0).path("styleId").asInt());
        assertTrue(frozen.path("designFileId").isNull());
        verify(copies).cover(eq(100L), eq(List.of(11L)), eq("tester"));
        verify(copies).removeCoverage(eq(9L), eq(List.of(11L)));
        verify(copies).transition(any(), eq(FilmLifecycleEnums.CopyStatus.REMAINING), eq("tester"));
        verify(attachments, never()).uploadAttachment(any(), anyString(), anyLong(), any());
        verify(copies, never()).bindSplitDesign(anyLong(), anyLong(), any(), any(), anyString());
    }

    @Test
    void croppedImageIsUploadedToChildCopyAndRecordedWithSource() throws Exception {
        when(attachments.uploadAttachment(any(), eq("film_copy"), eq(100L), isNull())).thenReturn(555L);
        String image = "data:image/png;base64,AAAA";
        String source = "{\"source\":\"CROP\",\"motherCopyId\":9,\"motherFileId\":501,"
                + "\"x\":10,\"y\":20,\"width\":120,\"height\":80}";
        service.split(9L, split(new FilmCommands.SplitChild(
                "子片", null, source, image, List.of(11L))));

        verify(attachments).uploadAttachment(any(), eq("film_copy"), eq(100L), isNull());
        var snapshot = ArgumentCaptor.forClass(Object.class);
        verify(copies).bindSplitDesign(eq(100L), eq(555L), eq(source), snapshot.capture(), eq("tester"));
        var frozen = JSON.readTree(MaintenanceAuditRepository.json(snapshot.getValue()));
        assertEquals(555, frozen.path("designFileId").asLong());
        assertEquals("CROP", frozen.path("designSource").path("source").asText());
        assertEquals(501, frozen.path("designSource").path("motherFileId").asLong());
    }

    @Test
    void duplicateStyleAcrossChildrenIsRejected() {
        var error = assertThrows(BusinessException.class, () -> service.split(9L, split(
                new FilmCommands.SplitChild("子片1", null, null, List.of(11L)),
                new FilmCommands.SplitChild("子片2", null, null, List.of(11L)))));
        assertTrue(error.getMessage().contains("不能重复分配"));
        verify(copies, never()).createSplitCopy(anyString(), any(), any(), anyLong(), any(), any(), any(), anyString());
    }

    @Test
    void styleOutsideMotherCoverageIsRejected() {
        var error = assertThrows(BusinessException.class, () -> service.split(9L,
                split(new FilmCommands.SplitChild("子片", null, null, List.of(99L)))));
        assertTrue(error.getMessage().contains("必须属于母片覆盖"));
    }

    @Test
    void requestOnlyCopyCannotBeSplit() {
        when(copies.lock(9L)).thenReturn(new FilmCopyLifecycleRepository.Copy(
                9L, "FC-2612-0009", 0L, null, null, FilmLifecycleEnums.CopyStatus.REQUESTED, 0,
                null, null, 7L, SNAPSHOT, null, null, null, null, null, null, null));
        var error = assertThrows(BusinessException.class, () -> service.split(9L,
                new FilmCommands.Split(List.of(new FilmCommands.SplitChild("子片", null, null, List.of(11L))),
                        0, "op-requested")));
        assertTrue(error.getMessage().contains("只有可用或剩余可用"));
    }

    @Test
    void childCopyDesignReplacementRecordsOldAndNewAttachment() {
        var before = copyRow(9L, "FC-2612-0009", "AVAILABLE", 2);
        before.put("designFileId", 501L);
        before.put("designSourceJson", "{\"source\":\"CROP\"}");
        when(query.copy(9L)).thenReturn(before);
        var file = new SysAttachment();
        file.setId(555L);
        file.setBizType("film_copy");
        file.setBizId(9L);
        file.setFileName("子片换图.png");
        file.setFileType("image/png");
        when(attachments.getById(555L)).thenReturn(file);

        service.bindDesign(9L, new FilmCommands.CopyDesign(
                555L, "{\"source\":\"UPLOAD\"}", 2, "客户换图"));

        verify(copies).bindCopyDesign(any(FilmCopyLifecycleRepository.Copy.class), eq(555L),
                eq("{\"source\":\"UPLOAD\"}"), any(), eq("tester"));
        verify(audit).object(eq("FILM_COPY"), eq(9L), eq("DESIGN_REPLACE"), anyMap(), anyMap(),
                contains("旧附件 #501 → 新附件 #555"), eq("tester"), isNull());
    }

    @Test
    void childCopyDesignRejectsNonImageAttachment() {
        var before = copyRow(9L, "FC-2612-0009", "AVAILABLE", 2);
        before.put("designFileId", 501L);
        when(query.copy(9L)).thenReturn(before);
        var file = new SysAttachment();
        file.setId(556L);
        file.setBizType("film_copy");
        file.setBizId(9L);
        file.setFileName("子片.pdf");
        file.setFileType("application/pdf");
        when(attachments.getById(556L)).thenReturn(file);

        var error = assertThrows(BusinessException.class,
                () -> service.bindDesign(9L, new FilmCommands.CopyDesign(556L, null, 2, "换图")));
        assertTrue(error.getMessage().contains("PNG/JPG/TIFF"));
        verify(copies, never()).bindCopyDesign(any(), anyLong(), any(), any(), anyString());
    }

    @Test
    void legacyFilmEntryStillSplitsPhysicalCopy() {
        var result = service.split(7L, 9L, split(
                new FilmCommands.SplitChild("子片", 201L, null, List.of(11L))));
        assertEquals(List.of(100L), result.get("childCopyIds"));
        verify(copies).createSplitCopy(anyString(), isNull(), eq(7L), eq(9L), any(),
                eq(FilmLifecycleEnums.CopyStatus.AVAILABLE), isNull(), eq("tester"));
        // 老入口传已有附件ID：不再上传、不再建子档案，只挂到实物子片。
        verify(attachments, never()).uploadAttachment(any(), anyString(), anyLong(), any());
    }
}
