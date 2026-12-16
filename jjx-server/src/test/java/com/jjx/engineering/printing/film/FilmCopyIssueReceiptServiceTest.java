package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.*;

/**
 * 出片登记 / 回片登记用例（任务码 dev-20261209-013）：三段式状态机只走真实服务，
 * 待出片(REQUESTED) → 待回片(ISSUED) → 可用(AVAILABLE)；未回片的片不产生可用状态。
 */
class FilmCopyIssueReceiptServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SNAPSHOT = """
        {"model":"MULTI_ISSUE","styles":[{"styleId":11,"styleNo":"ST-11"}]}
        """;

    private FilmCopyLifecycleRepository copies;
    private FilmCopyLifecycleQuery query;
    private FilmRequestRepository requests;
    private MaintenanceAuditRepository audit;
    private FilmCopyLifecycleService service;
    private EngineeringStorageLocationQuery storageLocations;
    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        var films = mock(FilmQuery.class);
        var filmLocks = mock(FilmStyleImpactRepository.class);
        var styleLocks = mock(StyleDeletionRepository.class);
        copies = mock(FilmCopyLifecycleRepository.class);
        query = mock(FilmCopyLifecycleQuery.class);
        requests = mock(FilmRequestRepository.class);
        audit = mock(MaintenanceAuditRepository.class);
        storageLocations = mock(EngineeringStorageLocationQuery.class);
        service = new FilmCopyLifecycleService(films, filmLocks, styleLocks, copies, query, requests,
                audit, mock(RedisSequenceService.class), mock(FilmVersionService.class),
                mock(ISysAttachmentService.class), storageLocations);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        when(audit.receipt(anyString())).thenReturn(null);
        when(storageLocations.filmWarehouseId()).thenReturn(6L);
        when(storageLocations.location(210L)).thenReturn(new EngineeringStorageLocationQuery.LocationRef(
                210L, 6L, null, "FA-R01L01B01", "A区-01架-01层-01格", "0"));
        when(storageLocations.childrenCount(210L)).thenReturn(0);
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    private static FilmCopyLifecycleRepository.Copy copy(FilmLifecycleEnums.CopyStatus status, int revision) {
        return new FilmCopyLifecycleRepository.Copy(5L, "FC-2612-0005", 3L, 7L, null, status, revision,
                501L, 12L, null, SNAPSHOT, null, null, null, null, null, null, null);
    }

    private Map<String, Object> row(String status) {
        var row = new LinkedHashMap<String, Object>();
        row.put("copyId", 5L);
        row.put("copyNo", "FC-2612-0005");
        row.put("filmId", 3L);
        row.put("requestId", 7L);
        row.put("status", status);
        row.put("revision", 1);
        row.put("contentSnapshot", SNAPSHOT);
        return row;
    }

    @Test
    void issueMovesRequestedToIssuedAndRecordsOperator() {
        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.REQUESTED, 1));
        when(query.copy(5L)).thenReturn(row("ISSUED"));

        var result = service.issueCopy(5L, new FilmCommands.CopyIssue(1, "op-issue"));

        assertEquals("ISSUED", result.get("status"));
        verify(copies).transition(any(), eq(FilmLifecycleEnums.CopyStatus.ISSUED), eq("tester"));
        var event = ArgumentCaptor.forClass(Map.class);
        verify(audit).lifecycleEvent(eq(5L), eq("ISSUE"), event.capture(), any(),
                eq("登记出片（片子已做出来）"), eq("tester"), eq("op-issue"));
        assertEquals("REQUESTED", event.getValue().get("status"));
    }

    @Test
    void issueRejectsCopiesThatAreNotPendingIssue() {
        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.ISSUED, 1));

        var error = assertThrows(BusinessException.class,
                () -> service.issueCopy(5L, new FilmCommands.CopyIssue(1, "op-issue-again")));

        assertTrue(error.getMessage().contains("只有待出片的底片"));
        verify(copies, never()).transition(any(), any(), anyString());
    }

    @Test
    void receiptMovesIssuedToAvailableAndKeepsIdentity() {
        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.ISSUED, 1));
        when(query.requestId(5L)).thenReturn(7L);
        when(requests.lock(7L)).thenReturn(new FilmRequestRepository.Request(7L, 3L, 1, "PENDING"));
        when(query.requestCopies(7L)).thenAnswer(invocation -> List.of(row("AVAILABLE")));
        when(query.copy(5L)).thenReturn(row("AVAILABLE"));

        var result = service.receiveCopy(5L, new FilmCommands.CopyReceipt("FC-2612-0005", 210L, 2,
                "300 × 200 mm", "PET", new BigDecimal("0.125"), 1, "op-receipt"));

        assertEquals("AVAILABLE", result.get("status"));
        verify(copies).receive(any(), any(FilmCommands.CopyReceipt.class), any(), eq("tester"));
        verify(audit).lifecycleEvent(eq(5L), eq("RECEIVE"), any(), any(),
                eq("登记回片，转可用"), eq("tester"), eq("op-receipt"));
        verify(requests).progress(eq(7L), eq(FilmLifecycleEnums.RequestStatus.DONE), eq("tester"));
    }

    @Test
    void receiptRejectsPendingIssueAndChangedCopyNo() {
        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.REQUESTED, 1));
        when(query.requestId(5L)).thenReturn(7L);
        when(requests.lock(7L)).thenReturn(new FilmRequestRepository.Request(7L, 3L, 1, "PENDING"));

        var error = assertThrows(BusinessException.class,
                () -> service.receiveCopy(5L, new FilmCommands.CopyReceipt(null, 210L, null, null, null, null, 1, "op-receipt")));
        assertTrue(error.getMessage().contains("只有待回片的底片"));

        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.ISSUED, 1));
        var changed = assertThrows(BusinessException.class,
                () -> service.receiveCopy(5L, new FilmCommands.CopyReceipt("FC-OTHER", 210L, null, null, null, null, 1, "op-receipt-2")));
        assertTrue(changed.getMessage().contains("不能更换片号"));
        verify(copies, never()).receive(any(), any(FilmCommands.CopyReceipt.class), any(), anyString());
    }

    @Test
    void receiptRejectsMissingOtherWarehouseDisabledNonLeafAndInvalidSlot() {
        when(copies.lock(5L)).thenReturn(copy(FilmLifecycleEnums.CopyStatus.ISSUED, 1));
        when(storageLocations.location(211L)).thenReturn(new EngineeringStorageLocationQuery.LocationRef(
                211L, 7L, null, "OTHER", "他仓库位", "0"));
        when(storageLocations.location(212L)).thenReturn(new EngineeringStorageLocationQuery.LocationRef(
                212L, 6L, null, "FA-DIS", "停用格", "1"));
        when(storageLocations.location(213L)).thenReturn(new EngineeringStorageLocationQuery.LocationRef(
                213L, 6L, null, "FA-LEVEL", "非末级层", "0"));
        when(storageLocations.childrenCount(213L)).thenReturn(1);
        when(storageLocations.location(214L)).thenReturn(null);

        assertMessage("请选择菲林仓", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, null, null, null, null, null, 1, "op-1")));
        assertMessage("小格号", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 210L, 0, null, null, null, 1, "op-2")));
        assertMessage("小格号", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 210L, 100, null, null, null, 1, "op-3")));
        assertMessage("菲林仓（WH-FLM）", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 211L, null, null, null, null, 1, "op-4")));
        assertMessage("已停用", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 212L, null, null, null, null, 1, "op-5")));
        assertMessage("末级", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 213L, null, null, null, null, 1, "op-6")));
        assertMessage("库位不存在", () -> service.receiveCopy(5L,
                new FilmCommands.CopyReceipt(null, 214L, null, null, null, null, 1, "op-7")));
        verify(copies, never()).receive(any(), any(FilmCommands.CopyReceipt.class), any(), anyString());
    }

    private static void assertMessage(String fragment, org.junit.jupiter.api.function.Executable action) {
        var error = assertThrows(BusinessException.class, action);
        assertTrue(error.getMessage().contains(fragment), error.getMessage());
    }
}
