package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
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
 * 拼版服务用例（任务码 dev-20261208-160）：按拼版出片时每行按自己的版本冻结；
 * 快照自包含，后续改色/升版不改写已出片；同版本组合重复出片需填原因强制；operationId 幂等。
 */
class FilmImpositionServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SIGNATURE = "11:31:2,12:31:2,13:31:2,21:32:3,22:32:3";

    private FilmImpositionRepository impositions;
    private FilmImpositionQuery query;
    private FilmCopyLifecycleRepository copies;
    private FilmVersionService versions;
    private StyleDeletionRepository styleLocks;
    private MaintenanceAuditRepository audit;
    private RedisSequenceService numbers;
    private ISysAttachmentService attachments;
    private FilmImpositionService service;
    private MockedStatic<SecurityUtils> security;

    private static final long DESIGN_FILE = 7001L;

    @BeforeEach
    void setUp() {
        impositions = mock(FilmImpositionRepository.class);
        query = mock(FilmImpositionQuery.class);
        copies = mock(FilmCopyLifecycleRepository.class);
        versions = mock(FilmVersionService.class);
        styleLocks = mock(StyleDeletionRepository.class);
        audit = mock(MaintenanceAuditRepository.class);
        numbers = mock(RedisSequenceService.class);
        attachments = mock(ISysAttachmentService.class);
        service = new FilmImpositionService(impositions, query, copies, versions, styleLocks, audit, numbers,
                attachments);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        when(audit.receipt(anyString())).thenReturn(null);
        when(impositions.lock(7L)).thenReturn(new FilmImpositionRepository.Imposition(
                7L, "IM-2612-0001", "双产品拼版", "ACTIVE", 0, null, null, null));
        when(styleLocks.lockStatuses(anyCollection())).thenReturn(Map.of(
                11L, "ACTIVE", 12L, "ACTIVE", 13L, "ACTIVE", 21L, "ACTIVE", 22L, "ACTIVE"));
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("FC-2612-0001");
        when(copies.createImpositionCopy(anyString(), eq(7L), any(), any(), eq(FilmLifecycleEnums.CopyStatus.AVAILABLE),
                eq("tester"))).thenReturn(900L, 901L);
        when(versions.freezeVersion(anyLong(), anyLong(), anyList())).thenAnswer(invocation ->
                frozen(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    /** 拼版：YL-001 三行(V2) + YL-002 两行(V3)，行版本各自独立。 */
    private void stubLines() {
        when(query.lines(7L)).thenReturn(List.of(
                line(1, 11, 31, 2, 1, "ST-11", "YL-001-MEOO", "抽屉盒", 0),
                line(2, 12, 31, 2, 1, "ST-12", "YL-001-MEOO", "抽屉盒", 80),
                line(3, 13, 31, 2, 1, "ST-13", "YL-001-MEOO", "抽屉盒", 160),
                line(4, 21, 32, 3, 2, "ST-21", "YL-002-MEOO", "手提袋", 0),
                line(5, 22, 32, 3, 2, "ST-22", "YL-002-MEOO", "手提袋", 80)));
    }

    /** 拼版图已绑定且指纹与当前行一致：出片前置条件。 */
    private void stubDesign() {
        String fingerprint = FilmImpositionService.designFingerprint(query.lines(7L));
        when(impositions.lock(7L)).thenReturn(new FilmImpositionRepository.Imposition(
                7L, "IM-2612-0001", "双产品拼版", "ACTIVE", 0, null, DESIGN_FILE, fingerprint));
    }

    private static Map<String, Object> line(long lineId, long styleId, long versionId, int versionNo,
                                            long productId, String styleNo, String productCode,
                                            String productName, int x) {
        var row = new LinkedHashMap<String, Object>();
        row.put("lineId", lineId);
        row.put("styleId", styleId);
        row.put("filmVersionId", versionId);
        row.put("versionNo", versionNo);
        row.put("productId", productId);
        row.put("productCode", productCode);
        row.put("productName", productName);
        row.put("styleNo", styleNo);
        row.put("name", "色版" + styleId);
        row.put("colorNo", "PANTONE-" + styleId);
        row.put("x", new BigDecimal(x));
        row.put("y", BigDecimal.ZERO);
        row.put("rotation", 0);
        row.put("sortNo", lineId);
        return row;
    }

    @SuppressWarnings("unchecked")
    private static ObjectNode frozen(long productId, long versionId, List<Long> styleIds) {
        int versionNo = versionId == 31 ? 2 : 3;
        var node = JSON.createObjectNode();
        node.put("model", FilmVersionSnapshot.MODEL);
        node.put("schemaVersion", 1);
        node.put("productId", productId);
        node.put("masterId", versionId + 1000);
        node.put("versionId", versionId);
        node.put("versionNo", versionNo);
        var film = node.putObject("sourceFilm");
        film.put("filmId", productId == 1 ? 101 : 102);
        film.put("filmNo", productId == 1 ? "FL-101" : "FL-102");
        film.put("designFileId", productId == 1 ? 501 : 502);
        var styles = node.putArray("styles");
        for (Long styleId : styleIds) {
            var style = styles.addObject();
            style.put("styleId", styleId);
            style.put("styleNo", "ST-" + styleId);
            style.put("name", "色版" + styleId);
            style.put("productId", productId);
            style.put("colorNo", "PANTONE-" + styleId);
            style.put("printSide", "正面");
            style.put("finish", "光油");
            style.put("mesh", 305);
            style.put("inkColor", "PANTONE-" + styleId);
        }
        return node;
    }

    private static FilmImpositionCommands.Issue issue(String operation, int quantity) {
        return new FilmImpositionCommands.Issue(BigDecimal.valueOf(quantity), "张", null, null, operation);
    }

    @Test
    void issueFreezesEachLineVersionAndCoversEveryStyle() throws Exception {
        stubLines();
        stubDesign();
        when(query.usableCopies(7L)).thenReturn(List.of());

        var result = service.issue(7L, issue("op-1", 2));

        assertEquals("IM-2612-0001", result.get("impositionNo"));
        assertEquals(List.of(900L, 901L), result.get("copyIds"));
        assertEquals(2, result.get("quantity"));
        assertEquals(5, result.get("styleCount"));
        assertEquals(2L, result.get("productCount"));
        assertEquals(SIGNATURE, result.get("linesSignature"));

        // 按版本分组冻结：同一版本只读一次，行版本不追最新。
        verify(versions).freezeVersion(eq(1L), eq(31L), eq(List.of(11L, 12L, 13L)));
        verify(versions).freezeVersion(eq(2L), eq(32L), eq(List.of(21L, 22L)));

        var snapshot = ArgumentCaptor.forClass(Object.class);
        verify(copies, times(2)).createImpositionCopy(anyString(), eq(7L),
                eq(DESIGN_FILE), snapshot.capture(), eq(FilmLifecycleEnums.CopyStatus.AVAILABLE), eq("tester"));
        var frozen = JSON.readTree(MaintenanceAuditRepository.json(snapshot.getValue()));
        assertEquals("FILM_IMPOSITION", frozen.path("model").asText());
        assertEquals(7, frozen.path("impositionId").asLong());
        assertEquals("IM-2612-0001", frozen.path("impositionNo").asText());
        assertEquals(DESIGN_FILE, frozen.path("designFileId").asLong());
        assertEquals(SIGNATURE, frozen.path("linesSignature").asText());
        var lines = frozen.path("lines");
        assertEquals(5, lines.size());
        assertEquals(2, lines.get(0).path("versionNo").asInt());
        assertEquals(31, lines.get(0).path("filmVersionId").asLong());
        assertEquals("YL-001-MEOO", lines.get(0).path("productCode").asText());
        assertEquals(3, lines.get(3).path("versionNo").asInt());
        assertEquals(32, lines.get(3).path("filmVersionId").asLong());
        assertEquals("YL-002-MEOO", lines.get(3).path("productCode").asText());

        // 每张片覆盖拼版全部色版行；出片即实物可用。
        verify(copies).cover(eq(900L), eq(Set.of(11L, 12L, 13L, 21L, 22L)), eq("tester"));
        verify(copies).cover(eq(901L), eq(Set.of(11L, 12L, 13L, 21L, 22L)), eq("tester"));
        verify(audit, times(2)).lifecycleEvent(anyLong(), eq(FilmLifecycleEnums.Action.ISSUE_BY_IMPOSITION.name()),
                anyMap(), anyMap(), contains("IM-2612-0001"), eq("tester"), eq("op-1"));
    }

    @Test
    void sameSignatureNeedsForceReasonBeforeReissue() throws Exception {
        stubLines();
        stubDesign();
        String snapshot = MaintenanceAuditRepository.json(Map.of("linesSignature", SIGNATURE));
        when(query.usableCopies(7L)).thenReturn(List.of(
                Map.of("copyNo", "FC-2612-0009", "contentSnapshot", snapshot)));

        var blocked = assertThrows(BusinessException.class, () -> service.issue(7L, issue("op-2", 1)));
        assertTrue(blocked.getMessage().contains("已存在可用底片 FC-2612-0009"));
        verify(copies, never()).createImpositionCopy(anyString(), anyLong(), any(), any(), any(), anyString());

        var noReason = assertThrows(BusinessException.class, () -> service.issue(7L,
                new FilmImpositionCommands.Issue(BigDecimal.ONE, "张", null, null, "op-3", true, " ")));
        assertTrue(noReason.getMessage().contains("强制重复出片必须填写原因"));

        service.issue(7L, new FilmImpositionCommands.Issue(
                BigDecimal.ONE, "张", null, null, "op-4", true, "客户补单"));
        verify(copies).createImpositionCopy(anyString(), eq(7L), any(), any(),
                eq(FilmLifecycleEnums.CopyStatus.AVAILABLE), eq("tester"));
    }

    @Test
    void sameOperationIdReplaysPreviousResult() {
        stubLines();
        stubDesign();
        when(query.usableCopies(7L)).thenReturn(List.of());
        var first = service.issue(7L, issue("op-5", 1));
        assertEquals(List.of(900L), first.get("copyIds"));

        var hash = ArgumentCaptor.forClass(String.class);
        verify(audit).lifecycleReceipt(eq("FILM_IMPOSITION"), eq(7L), eq("ISSUE"), eq("tester"),
                eq("op-5"), hash.capture(), anyMap());
        when(audit.receipt("op-5")).thenReturn(new MaintenanceAuditRepository.Receipt(
                hash.getValue(), Map.of("impositionId", 7L, "copyIds", List.of(900L))));

        var replay = service.issue(7L, issue("op-5", 1));
        assertEquals(List.of(900L), replay.get("copyIds"));
        verify(copies, times(1)).createImpositionCopy(anyString(), anyLong(), any(), any(), any(), anyString());
    }

    @Test
    void disabledImpositionCannotIssue() {
        when(impositions.lock(7L)).thenReturn(new FilmImpositionRepository.Imposition(
                7L, "IM-2612-0001", "双产品拼版", "DISABLED", 1, null, null, null));
        var error = assertThrows(BusinessException.class, () -> service.issue(7L, issue("op-6", 1)));
        assertTrue(error.getMessage().contains("拼版已停用"));
        verify(copies, never()).createImpositionCopy(anyString(), anyLong(), any(), any(), any(), anyString());
    }

    @Test
    void createRejectsDuplicateStyleAndKeepsVersionNumbers() {
        when(versions.productOf(31L)).thenReturn(1L);
        when(versions.productOf(32L)).thenReturn(2L);
        var duplicate = assertThrows(BusinessException.class, () -> service.create(
                new FilmImpositionCommands.Save("拼版", null, List.of(
                        new FilmImpositionCommands.LineInput(11L, 31L, null, null, null, null),
                        new FilmImpositionCommands.LineInput(11L, 31L, null, null, null, null)), null)));
        assertTrue(duplicate.getMessage().contains("不能重复加入拼版"));

        when(impositions.create(anyString(), any(), any(), eq("tester"))).thenReturn(7L);
        var createdDetail = new LinkedHashMap<String, Object>();
        createdDetail.put("impositionId", 7L);
        createdDetail.put("impositionNo", "IM-2612-0001");
        when(query.detail(7L)).thenReturn(createdDetail);
        var created = service.create(new FilmImpositionCommands.Save("双产品拼版", "说明", List.of(
                new FilmImpositionCommands.LineInput(21L, 32L, new BigDecimal("12.5"), BigDecimal.ZERO, 90, 2),
                new FilmImpositionCommands.LineInput(11L, 31L, BigDecimal.ZERO, new BigDecimal("9"), null, 1)), null));
        assertEquals(7L, created.get("impositionId"));

        var lines = ArgumentCaptor.forClass(List.class);
        verify(impositions).replaceLines(eq(7L), lines.capture(), eq("tester"));
        assertEquals(2, lines.getValue().size());
        var first = (FilmImpositionRepository.Line) lines.getValue().get(0);
        // 锁序：按产品/版本升序冻结，YL-001 的行排在前。
        assertEquals(11L, first.styleId());
        assertEquals(31L, first.filmVersionId());
        assertEquals(2, first.versionNo());
        assertEquals(0, new BigDecimal("9").compareTo(first.y()));
        var second = (FilmImpositionRepository.Line) lines.getValue().get(1);
        assertEquals(90, second.rotation());
        assertEquals(0, new BigDecimal("12.5").compareTo(second.x()));
    }

    @Test
    void issueRequiresDesignImage() {
        stubLines();
        when(query.usableCopies(7L)).thenReturn(List.of());
        var error = assertThrows(BusinessException.class, () -> service.issue(7L, issue("op-no-design", 1)));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("请先上传拼版图"));
        verify(copies, never()).createImpositionCopy(anyString(), anyLong(), any(), any(), any(), anyString());
    }

    @Test
    void issueBlocksWhenDesignFingerprintDoesNotMatchCurrentLayout() {
        stubLines();
        when(query.usableCopies(7L)).thenReturn(List.of());
        when(impositions.lock(7L)).thenReturn(new FilmImpositionRepository.Imposition(
                7L, "IM-2612-0001", "双产品拼版", "ACTIVE", 0, null, DESIGN_FILE,
                "0000000000000000000000000000000000000000000000000000000000000000"));
        var error = assertThrows(BusinessException.class, () -> service.issue(7L, issue("op-stale", 1)));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("待更新"));
        verify(copies, never()).createImpositionCopy(anyString(), anyLong(), any(), any(), any(), anyString());
    }

    @Test
    void designStatusIsDerivedFromStoredFingerprint() {
        stubLines();
        var lines = query.lines(7L);
        String current = FilmImpositionService.designFingerprint(lines);
        assertEquals("NONE", FilmImpositionService.designStatus(null, null, lines));
        assertEquals("STALE", FilmImpositionService.designStatus(DESIGN_FILE, null, lines));
        assertEquals("STALE", FilmImpositionService.designStatus(DESIGN_FILE, "old", lines));
        assertEquals("OK", FilmImpositionService.designStatus(DESIGN_FILE, current, lines));
    }

    @Test
    void bindDesignStoresCurrentFingerprintAndAuditsOldAndNewAttachment() {
        stubLines();
        var file = new SysAttachment();
        file.setId(501L);
        file.setBizType("film_imposition");
        file.setBizId(7L);
        file.setFileName("拼版图.png");
        file.setFileType("image/png");
        when(attachments.getById(501L)).thenReturn(file);
        String fingerprint = FilmImpositionService.designFingerprint(query.lines(7L));
        var detail = new LinkedHashMap<String, Object>();
        detail.put("impositionId", 7L);
        detail.put("impositionNo", "IM-2612-0001");
        detail.put("designFileId", 501L);
        detail.put("designFingerprint", fingerprint);
        when(query.detail(7L)).thenReturn(detail);

        var result = service.bindDesign(7L, new FilmImpositionCommands.Design(501L, 0, "客户改版"));

        assertEquals(501L, result.get("designFileId"));
        verify(impositions).bindDesign(any(FilmImpositionRepository.Imposition.class), eq(501L),
                eq(fingerprint), eq("tester"));
        verify(audit).object(eq("FILM_IMPOSITION"), eq(7L), eq("DESIGN_UPLOAD"), anyMap(), anyMap(),
                contains("旧附件 无 → 新附件 #501"), eq("tester"), isNull());
    }

    @Test
    void bindDesignRequiresReasonWhenReplacingExistingImage() {
        stubLines();
        when(impositions.lock(7L)).thenReturn(new FilmImpositionRepository.Imposition(
                7L, "IM-2612-0001", "双产品拼版", "ACTIVE", 0, null, 501L, "old"));
        var file = new SysAttachment();
        file.setId(502L);
        file.setBizType("film_imposition");
        file.setBizId(7L);
        file.setFileName("拼版图2.png");
        file.setFileType("image/png");
        when(attachments.getById(502L)).thenReturn(file);

        var error = assertThrows(BusinessException.class,
                () -> service.bindDesign(7L, new FilmImpositionCommands.Design(502L, 0, " ")));
        assertTrue(error.getMessage().contains("换图必须填写原因"));
        verify(impositions, never()).bindDesign(any(), anyLong(), anyString(), anyString());
    }

    @Test
    void bindDesignRejectsNonImageAttachment() {
        stubLines();
        var file = new SysAttachment();
        file.setId(502L);
        file.setBizType("film_imposition");
        file.setBizId(7L);
        file.setFileName("拼版图.pdf");
        file.setFileType("application/pdf");
        when(attachments.getById(502L)).thenReturn(file);

        var error = assertThrows(BusinessException.class,
                () -> service.bindDesign(7L, new FilmImpositionCommands.Design(502L, 0, null)));
        assertTrue(error.getMessage().contains("PNG/JPG/TIFF"));
        verify(impositions, never()).bindDesign(any(), anyLong(), anyString(), anyString());
    }

    @Test
    void createRejectsDisabledStyleAndBadRotation() {
        when(versions.productOf(31L)).thenReturn(1L);
        when(styleLocks.lockStatuses(anyCollection())).thenReturn(Map.of(11L, "DISABLED"));
        var disabled = assertThrows(BusinessException.class, () -> service.create(
                new FilmImpositionCommands.Save("拼版", null, List.of(
                        new FilmImpositionCommands.LineInput(11L, 31L, null, null, null, null)), null)));
        assertTrue(disabled.getMessage().contains("启用中的色版行"));

        when(styleLocks.lockStatuses(anyCollection())).thenReturn(Map.of(11L, "ACTIVE"));
        var rotation = assertThrows(BusinessException.class, () -> service.create(
                new FilmImpositionCommands.Save("拼版", null, List.of(
                        new FilmImpositionCommands.LineInput(11L, 31L, null, null, 45, null)), null)));
        assertTrue(rotation.getMessage().contains("旋转角度"));
    }
}
