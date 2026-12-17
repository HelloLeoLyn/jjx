package com.jjx.sales.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.entity.*;
import com.jjx.sales.dto.save.SampleProcessPlanDTO;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.mapper.*;
import com.jjx.system.utils.SecurityUtils;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.util.*;
import java.math.BigDecimal;
import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** 真实业务服务+Spring事务；mapper以JDBC写本地H2，非真实业务MySQL。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = org.mockito.quality.Strictness.LENIENT)
class SampleUnifiedPlanSaveTest {
    @Mock com.jjx.inventory.service.impl.InventoryAlertServiceImpl inventoryAlertService;
    @Mock OrderMapper orders;
    @Mock SalesSampleProcessMapper processes;
    @Mock SalesSampleBomMapper materials;
    @Spy com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    @InjectMocks SampleOrderServiceImpl target;
    JdbcTemplate jdbc;
    SampleOrderServiceImpl service;

    @BeforeEach void setup() {
        lenient().when(orders.selectByIdForUpdate(10L)).thenAnswer(call -> orders.selectById(10L));
        lenient().when(processes.lockSampleProfile(10L)).thenAnswer(call -> orders.selectById(10L));
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:unified_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE test_order(id BIGINT PRIMARY KEY,note VARCHAR(2000),status INT,current_process VARCHAR(100))");
        jdbc.execute("CREATE TABLE test_process(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(100),status INT,start_time TIMESTAMP,materials VARCHAR(2000),params VARCHAR(2000),major_category VARCHAR(20))");
        jdbc.execute("CREATE TABLE test_bom(id BIGINT AUTO_INCREMENT PRIMARY KEY,name VARCHAR(100),split VARCHAR(50),remark VARCHAR(100))");
        jdbc.update("INSERT INTO test_order VALUES(10,'旧备注',?,'旧工序')", SampleOrderStatusEnum.ENGINEERING.getValue());
        jdbc.update("INSERT INTO test_process VALUES(41,'旧工序',0,NULL,NULL,NULL,'ASSEMBLY')");
        jdbc.update("INSERT INTO test_bom(name,split) VALUES('旧材料',NULL)");
        when(orders.selectById(10L)).thenAnswer(call -> {
            Map<String,Object> row = jdbc.queryForMap("SELECT * FROM test_order WHERE id=10");
            var order = new SalesOrder(); order.setOrderId(10L);order.setDeleted(0);order.setSampleRound(1);
            order.setSampleStatus((Integer) row.get("STATUS"));order.setEngineeringNote((String) row.get("NOTE"));
            return order;
        });
        when(orders.updateById(any(SalesOrder.class))).thenAnswer(call -> {
            SalesOrder row=call.getArgument(0);
            if(row.getEngineeringNote()!=null) jdbc.update("UPDATE test_order SET note=? WHERE id=10",row.getEngineeringNote());
            return 1;
        });
        when(processes.selectList(any())).thenAnswer(call -> readProcesses());
        when(processes.selectByOrderAndRound(10L,1)).thenAnswer(call -> readProcesses());
        lenient().when(processes.deleteById(anyLong())).thenAnswer(call -> jdbc.update("DELETE FROM test_process WHERE id=?",(Long)call.getArgument(0)));
        lenient().when(processes.updateById(any(SalesSampleProcess.class))).thenAnswer(call -> {
            SalesSampleProcess row=call.getArgument(0);
            return jdbc.update("UPDATE test_process SET name=?,status=?,start_time=?,materials=?,params=?,major_category=? WHERE id=?",row.getProcessName(),row.getStatus(),row.getStartTime(),row.getMaterials(),row.getCustomProcessParams(),row.getMajorCategory(),row.getProcessId());
        });
        when(processes.insert(any(SalesSampleProcess.class))).thenAnswer(call -> {
            SalesSampleProcess row=call.getArgument(0);
            return jdbc.update("INSERT INTO test_process(name,status,start_time,materials,params,major_category) VALUES(?,?,?,?,?,?)",row.getProcessName(),row.getStatus(),row.getStartTime(),row.getMaterials(),row.getCustomProcessParams(),row.getMajorCategory());
        });
        when(materials.deleteById(anyLong())).thenAnswer(call -> jdbc.update("DELETE FROM test_bom WHERE id=?",(Long)call.getArgument(0)));
        when(materials.insert(any(SalesSampleBom.class))).thenAnswer(call -> {
            SalesSampleBom row=call.getArgument(0);return jdbc.update("INSERT INTO test_bom(name,split,remark) VALUES(?,?,?)",row.getMaterialName(),row.getSplit(),row.getRemark());
        });
        when(materials.selectByOrderId(10L)).thenAnswer(call -> jdbc.query("SELECT * FROM test_bom ORDER BY id",(rs,n)->{
            var row=new SalesSampleBom();row.setBomId(rs.getLong("id"));row.setOrderId(10L);row.setRoundNo(1);
            row.setMaterialName(rs.getString("name"));row.setSplit(rs.getString("split"));row.setRemark(rs.getString("remark"));
            row.setQuantity(BigDecimal.ONE);row.setUnit("PCS");return row;
        }));
        var proxy = new ProxyFactory(target);proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds),new AnnotationTransactionAttributeSource()));
        service=(SampleOrderServiceImpl) proxy.getProxy();
    }
    @Test void shortageRefreshRunsOnlyAfterBomCommitAndSeesCommittedMaterials() {
        doAnswer(call -> {
            // 新连接能看到材料，证明不是在 BOM 未提交时计算；真实预警服务使用 REQUIRES_NEW。
            try (var connection = jdbc.getDataSource().getConnection();
                 var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT name FROM test_bom WHERE remark IS NULL")) {
                assertTrue(result.next());
                assertEquals("新独立材料", result.getString(1));
            }
            return null;
        }).when(inventoryAlertService).checkSampleShortage(10L);
        try (var security = mockStatic(SecurityUtils.class)) {
            service.saveProcessPlan(10L, request());
        }
        verify(inventoryAlertService).checkSampleShortage(10L);
    }

    @Test void outerRollbackAfterBomSaveDoesNotRefreshAlerts() {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new DataSourceTransactionManager(jdbc.getDataSource()));
        try (var security = mockStatic(SecurityUtils.class)) {
            transaction.executeWithoutResult(status -> {
                service.saveProcessPlan(10L, request());
                verifyNoInteractions(inventoryAlertService);
                status.setRollbackOnly();
            });
        }
        verifyNoInteractions(inventoryAlertService);
        assertEquals("旧材料", jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL", String.class));
    }

    @Test void shortageRefreshFailureDoesNotUndoBomCommit() {
        doThrow(new IllegalStateException("预警暂时不可用")).when(inventoryAlertService).checkSampleShortage(10L);
        try (var security = mockStatic(SecurityUtils.class)) {
            service.saveProcessPlan(10L, request());
        }
        assertEquals("新独立材料", jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL", String.class));
    }

    List<SalesSampleProcess> readProcesses() {
        return jdbc.query("SELECT * FROM test_process ORDER BY id",(rs,n)->{
            var row=new SalesSampleProcess();row.setProcessId(rs.getLong("id"));row.setProcessName(rs.getString("name"));
            row.setStatus(rs.getInt("status"));Timestamp t=rs.getTimestamp("start_time");if(t!=null)row.setStartTime(t.toLocalDateTime());
            row.setOrderId(10L);row.setRoundNo(1);row.setMaterials(rs.getString("materials"));row.setCustomProcessParams(rs.getString("params"));row.setMajorCategory(rs.getString("major_category"));
            return row;
        });
    }
    SampleProcessPlanDTO request() {
        var dto=new SampleProcessPlanDTO();dto.setEngineeringNote("新备注");
        var item=new SampleProcessPlanDTO.Item();item.setProcessName("新组装");item.setStatus(0);item.setProcessId(41L);item.setMaterials("[{\"name\":\"面板\",\"qty\":1,\"split\":\"50mm\"}]");
        var print=new SampleProcessPlanDTO.Item();print.setProcessName("新印刷");print.setMajorCategory("PRINT");print.setCustomProcessParams("{\"printName\":\"新印刷\"}");
        dto.setItems(List.of(item,print));
        var bom=new SalesSampleBom();bom.setMaterialName("新独立材料");bom.setQuantity(BigDecimal.ONE);bom.setSplit("60mm");
        dto.setStandaloneMaterials(List.of(bom));return dto;
    }
    String note(){return jdbc.queryForObject("SELECT note FROM test_order WHERE id=10",String.class);}

    @Test void fullSaveCommitsNoteAssemblyPrintAndMaterialsTogether() {
        try(var security=mockStatic(SecurityUtils.class)) {service.saveProcessPlan(10L,request());}
        assertEquals("新备注",note());
        assertEquals(List.of("新组装","新印刷"),jdbc.queryForList("SELECT name FROM test_process ORDER BY id",String.class));
        assertEquals("新独立材料",jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL",String.class));
        assertEquals("60mm",jdbc.queryForObject("SELECT split FROM test_bom WHERE remark IS NULL",String.class));
        assertTrue(jdbc.queryForObject("SELECT materials FROM test_process WHERE name='新组装'",String.class).contains("50mm"));
        assertNull(jdbc.queryForObject("SELECT start_time FROM test_process WHERE name='新组装'",Timestamp.class));
        assertTrue(jdbc.queryForObject("SELECT params FROM test_process WHERE name='新印刷'",String.class).contains("新印刷"));
    }
    @Test void invalidSplitRollsBackWholeScheme() {
        var dto=request();dto.getStandaloneMaterials().getFirst().setSplit("1.5mm");
        try(var security=mockStatic(SecurityUtils.class)) {assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));}
        assertEquals("旧备注",note());assertEquals(41L,readProcesses().getFirst().getProcessId());
        assertEquals("旧材料",jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL",String.class));
    }
    @Test void noteOnlyKeepsProcessIdsExecutionAndMaterialRows() {
        jdbc.update("UPDATE test_process SET status=1,start_time=TIMESTAMP '2026-10-18 10:00:00'");
        var dto=new SampleProcessPlanDTO();dto.setEngineeringNote("只改备注");service.saveProcessPlan(10L,dto);
        assertEquals("只改备注",note());assertEquals(41L,readProcesses().getFirst().getProcessId());
        assertNotNull(readProcesses().getFirst().getStartTime());
        assertEquals("旧材料",jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL",String.class));
        verify(processes,never()).delete(any());verify(processes,never()).insert(any(SalesSampleProcess.class));
        verify(materials,never()).delete(any());
    }
    @Test void failureRollsBackNoteProcessAndMaterialChanges() {
        var dto=request();dto.getStandaloneMaterials().getFirst().setMaterialName(" ");
        try(var security=mockStatic(SecurityUtils.class)) {assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));}
        assertEquals("旧备注",note());assertEquals(41L,readProcesses().getFirst().getProcessId());
        assertEquals("旧工序",readProcesses().getFirst().getProcessName());
        assertEquals("旧材料",jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL",String.class));
    }
    @Test void omittedNotePreservesValueAndExplicitEmptyClearsIt() {
        jdbc.update("UPDATE test_process SET status=0,start_time=NULL");
        var dto=new SampleProcessPlanDTO();dto.setItems(List.of());
        try(var security=mockStatic(SecurityUtils.class)) {service.saveProcessPlan(10L,dto);}
        assertEquals("旧备注",note());dto.setEngineeringNote("");dto.setItems(null);service.saveProcessPlan(10L,dto);assertEquals("",note());
    }
    @Test void historyRoundCannotChangeNoteOrProcesses() {
        var dto=request();dto.setRoundNo(2);assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        assertEquals("旧备注",note());assertEquals(41L,readProcesses().getFirst().getProcessId());
    }
    @Test void noteLengthAndOriginalNoteStatusGuardRemainEnforced() {
        var dto=new SampleProcessPlanDTO();dto.setEngineeringNote("x".repeat(2001));assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        jdbc.update("UPDATE test_order SET status=?",SampleOrderStatusEnum.SAMPLE_READY.getValue());
        dto.setEngineeringNote("新备注");assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        assertEquals("旧备注",note());
    }
    @Test void unchangedNullNoteDoesNotBlockExistingPlanSaveOutsideEngineering() {
        jdbc.update("UPDATE test_order SET status=?,note=NULL",SampleOrderStatusEnum.SAMPLE_READY.getValue());
        var dto=request();dto.setEngineeringNote(null);
        try(var security=mockStatic(SecurityUtils.class)) {service.saveProcessPlan(10L,dto);}
        assertNull(note());assertEquals(2,readProcesses().size());
    }


    SampleProcessPlanDTO lockedRequest() {
        jdbc.update("UPDATE test_process SET status=1,start_time=TIMESTAMP '2026-10-18 10:00:00'");
        var dto = request();
        var locked = dto.getItems().getFirst();
        locked.setProcessName("旧工序"); locked.setStatus(1); locked.setMaterials(null);
        return dto;
    }

    @Test void unchangedExecutedRowIsPreservedWhilePendingRowAndBomAreSaved() {
        var dto = lockedRequest();
        try (var security = mockStatic(SecurityUtils.class)) { service.saveProcessPlan(10L, dto); }
        assertEquals(List.of("旧工序", "新印刷"), jdbc.queryForList("SELECT name FROM test_process ORDER BY id", String.class));
        assertEquals(Timestamp.valueOf("2026-10-18 10:00:00"), jdbc.queryForObject("SELECT start_time FROM test_process WHERE id=41", Timestamp.class));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM test_process WHERE id=41", Integer.class));
        verify(processes, never()).updateById(argThat((SalesSampleProcess row) -> Objects.equals(row.getProcessId(), 41L)));
        assertEquals("新独立材料", jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL", String.class));
    }

    @TestFactory java.util.stream.Stream<DynamicTest> executedPlanFieldsCannotBeChanged() {
        Map<String, java.util.function.Consumer<SampleProcessPlanDTO.Item>> changes = new LinkedHashMap<>();
        changes.put("名称", item -> item.setProcessName("篡改名称"));
        changes.put("色号参数", item -> item.setCustomProcessParams("{\"colorNo\":\"FAKE\"}"));
        changes.put("材料", item -> item.setMaterials("[{\"name\":\"新材料\",\"qty\":1}]"));
        changes.put("顺序", item -> item.setProcessOrder(9));
        changes.put("作业说明", item -> item.setProcessNote("改说明"));
        changes.put("备注", item -> item.setRemark("改备注"));
        changes.put("下标", item -> item.setIndexNumber(4));
        changes.put("标准工序", item -> item.setStdProcessId(88L));
        changes.put("结构", item -> item.setProcessCategory("DOWN_LINE"));
        changes.put("类别", item -> item.setMajorCategory("PRINT"));
        changes.put("样式", item -> item.setFilmStyleJson("{\"styles\":[{\"styleId\":99}]}"));
        changes.put("固定要求", item -> item.setPrintRequirements("{\"meshMin\":300}"));
        changes.put("状态", item -> item.setStatus(0));
        return changes.entrySet().stream().map(change -> DynamicTest.dynamicTest(change.getKey(), () -> {
            var dto = lockedRequest(); change.getValue().accept(dto.getItems().getFirst());
            try (var security = mockStatic(SecurityUtils.class)) {
                assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, dto));
            }
            assertEquals("旧备注", note());
            assertEquals("旧工序", readProcesses().getFirst().getProcessName());
            assertEquals("旧材料", jdbc.queryForObject("SELECT name FROM test_bom WHERE remark IS NULL", String.class));
            assertEquals(1, readProcesses().size());
        }));
    }

    @Test void deletingExecutedRowAndSpoofingStateAreRejectedBeforePlanWrites() {
        var deleted = lockedRequest(); deleted.setItems(List.of(deleted.getItems().getLast()));
        assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, deleted));
        assertEquals(1, readProcesses().size()); assertEquals("旧备注", note());
        jdbc.update("UPDATE test_process SET status=0,start_time=NULL");
        var spoofed = request(); spoofed.getItems().getFirst().setStatus(2);
        assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, spoofed));
        assertEquals(0, readProcesses().getFirst().getStatus());
        verify(processes, never()).deleteById(anyLong());
        verify(processes, never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void foreignRoundAndDuplicateProcessIdsCannotOverwriteCurrentPlan() {
        for (Long id : List.of(999L, 42L)) {
            var dto = request(); dto.getItems().getFirst().setProcessId(id);
            assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, dto));
        }
        var dto = request(); dto.getItems().getLast().setProcessId(41L);
        assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, dto));
        assertEquals("旧工序", readProcesses().getFirst().getProcessName());
        assertEquals("旧备注", note());
    }

    @Test void planAfterConcurrentExecutionReadsLockedLatestStateAndRejectsStalePendingDraft() throws Exception {
        // H2真实事务/锁模拟另一客户端先开始：资源预读可能旧，单头锁后必须读最新工序状态。
        var held = new java.util.concurrent.CountDownLatch(1);
        var preRead = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            jdbc.queryForObject("SELECT id FROM test_order WHERE id=10 FOR UPDATE", Long.class);
            return orders.selectById(10L);
        }).when(orders).selectByIdForUpdate(10L);
        when(processes.selectList(any())).thenAnswer(call -> { var rows = readProcesses(); preRead.countDown(); return rows; });
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var writer = executor.submit(() -> new org.springframework.transaction.support.TransactionTemplate(
                    new DataSourceTransactionManager(jdbc.getDataSource())).executeWithoutResult(tx -> {
                jdbc.queryForObject("SELECT id FROM test_order WHERE id=10 FOR UPDATE", Long.class);
                jdbc.update("UPDATE test_process SET status=1,start_time=CURRENT_TIMESTAMP WHERE id=41"); held.countDown();
                try { assertTrue(preRead.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
            }));
            assertTrue(held.await(5, java.util.concurrent.TimeUnit.SECONDS));
            var save = executor.submit(() -> assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, request())));
            writer.get(10, java.util.concurrent.TimeUnit.SECONDS); save.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertEquals(1, readProcesses().getFirst().getStatus()); assertEquals("旧工序", readProcesses().getFirst().getProcessName());
        assertEquals("旧备注", note());
    }

    @Test void independentBomSaveDoesNotDeleteProcessMirrorsAndHistoryIsReadonly() {
        jdbc.update("INSERT INTO test_bom(name,split,remark) VALUES('工序镜像',NULL,'sample-process-material:41')");
        var bom = new SalesSampleBom(); bom.setMaterialName("独立替换"); bom.setQuantity(BigDecimal.ONE);
        try (var security = mockStatic(SecurityUtils.class)) { service.saveSampleBom(10L, 1, List.of(bom)); }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM test_bom WHERE remark='sample-process-material:41'", Integer.class));
        assertThrows(BusinessException.class, () -> service.saveSampleBom(10L, 2, List.of()));
        var mirror = new SalesSampleBom(); mirror.setBomId(90L); mirror.setOrderId(10L); mirror.setRoundNo(1); mirror.setRemark("sample-process-material:41");
        when(materials.selectById(90L)).thenReturn(mirror);
        assertThrows(BusinessException.class, () -> service.deleteSampleBomItem(90L));
    }

    @Test void addingOrChangingMembersOfAnExecutingCompositeCardIsRejected() {
        var dto = lockedRequest(); var original = readProcesses().getFirst(); original.setProcessOrder(1);
        doReturn(List.of(original)).when(processes).selectList(any());
        dto.getItems().getFirst().setProcessOrder(1);
        var appended = dto.getItems().getLast(); appended.setMajorCategory("ASSEMBLY"); appended.setProcessOrder(1);
        assertThrows(BusinessException.class, () -> service.saveProcessPlan(10L, dto));
        assertEquals("旧备注", note()); assertEquals(1, readProcesses().size());
    }

}
