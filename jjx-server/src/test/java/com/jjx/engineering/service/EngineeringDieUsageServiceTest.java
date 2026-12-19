package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import com.jjx.engineering.repository.EngineeringDieUsageRepository.Die;
import com.jjx.engineering.repository.EngineeringDieUsageRepository.Usage;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EngineeringDieUsageServiceTest {
    JdbcTemplate db=mock(JdbcTemplate.class);
    EngineeringDieUsageRepository repository=mock(EngineeringDieUsageRepository.class);
    EngineeringResourceService service=new EngineeringResourceService(db);
    static Die die(DieStatus status,Integer quantity) { return new Die(1L,"D1","刀模一","冲切","规格","V1","柜1",status,quantity); }
    static Usage usage(DieUsageStatus status) { return new Usage(7L,1L,"借用甲",LocalDate.of(2026,12,5),1,"MO1","说明",status,status==DieUsageStatus.RETURNED?LocalDateTime.now():null); }
    @BeforeEach void setup(){
        ReflectionTestUtils.setField(service,"dieUsages",repository);
        when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,3));
        when(repository.unreturned(1L)).thenReturn(List.of());
    }

    @Test void fourMaintenanceActionsRejectBorrowedDieBeforeAnyMutationAndShowBorrowerAndDueDate() {
        when(repository.unreturned(1L)).thenReturn(List.of(usage(DieUsageStatus.BORROWED)));
        for(String action:List.of("REPAIR","STOP","REMAKE","SCRAP")) {
            var error=assertThrows(BusinessException.class,()->service.actOnDie(1L,Map.of("actionType",action,"newDieNo","D2")));
            assertTrue(error.getMessage().contains("仍在借"));assertTrue(error.getMessage().contains("借用甲"));assertTrue(error.getMessage().contains("2026-12-05"));
        }
        verifyNoInteractions(db);
    }

    @Test void returnedDieCanBeMaintainedAndTerminalDieStillCannotBeMaintained() {
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            assertEquals(1L,service.actOnDie(1L,Map.of("actionType","REPAIR")));
            verify(db).update(contains("UPDATE engineering_die SET status"),eq("MAINTENANCE"),any(),eq(1L));
            verify(db).update(contains("INSERT INTO engineering_resource_maintenance"),eq("DIE"),eq(1L),eq("REPAIR"),eq("AVAILABLE"),eq("MAINTENANCE"),isNull(),isNull(),isNull(),any());
        }
        for(var status:List.of(DieStatus.SCRAPPED,DieStatus.REPLACED)) {
            when(repository.lockDie(1L)).thenReturn(die(status,3));
            assertThrows(BusinessException.class,()->service.actOnDie(1L,Map.of("actionType","REPAIR")));
        }
    }

    @Test void terminalDieReturnIsRejectedAndDoesNotCloseUsageOrCreateHistory() {
        when(repository.findUsage(7L,false)).thenReturn(usage(DieUsageStatus.BORROWED));
        when(repository.findUsage(7L,true)).thenReturn(usage(DieUsageStatus.BORROWED));
        for(var status:List.of(DieStatus.SCRAPPED,DieStatus.REPLACED)) {
            when(repository.lockDie(1L)).thenReturn(die(status,3));
            var error=assertThrows(BusinessException.class,()->service.returnDie(7L));
            assertTrue(error.getMessage().contains("已报废或已重做"));
        }
        verify(repository,never()).returnUsage(anyLong(),anyString());verifyNoInteractions(db);
    }

    @Test void successfulReturnLocksParentBeforeUsageAndLogsOnceRepeatedReturnDoesNotLog() {
        when(repository.findUsage(7L,false)).thenReturn(usage(DieUsageStatus.BORROWED));
        when(repository.findUsage(7L,true)).thenReturn(usage(DieUsageStatus.BORROWED),usage(DieUsageStatus.RETURNED));
        when(repository.returnUsage(7L,"登记员")).thenReturn(true);
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            service.returnDie(7L);
            var order=inOrder(repository);order.verify(repository).findUsage(7L,false);order.verify(repository).lockDie(1L);order.verify(repository).findUsage(7L,true);order.verify(repository).returnUsage(7L,"登记员");
            assertThrows(BusinessException.class,()->service.returnDie(7L));
            verify(db,times(1)).update(contains("INSERT INTO engineering_resource_maintenance"),eq("DIE"),eq(1L),eq("RETURN"),eq("AVAILABLE"),eq("AVAILABLE"),isNull(),isNull(),contains("使用记录#7"),eq("登记员"));
            verify(db,never()).update(contains("UPDATE engineering_die"),any(Object[].class));
        }
    }

    @Test void borrowStillRequiresAvailableAndNoOutstandingUsageAndPositiveIntegralQuantity() {
        for(var status:List.of(DieStatus.MAINTENANCE,DieStatus.STOPPED,DieStatus.SCRAPPED,DieStatus.REPLACED)) {
            when(repository.lockDie(1L)).thenReturn(die(status,3));
            assertThrows(BusinessException.class,()->service.borrowDie(1L,Map.of("borrower","借用甲","quantity",1)));
        }
        when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,3));
        when(repository.unreturned(1L)).thenReturn(List.of(usage(DieUsageStatus.BORROWED)));
        assertThrows(BusinessException.class,()->service.borrowDie(1L,Map.of("borrower","借用甲")));
        when(repository.unreturned(1L)).thenReturn(List.of());
        for(Object quantity:List.of(0,-1,1.5,"abc","2147483648"))
            assertThrows(BusinessException.class,()->service.borrowDie(1L,Map.of("borrower","借用甲","quantity",quantity)));
        verifyNoInteractions(db);
    }

    @Test void knownQuantityCapsBorrowAndSuccessfulBorrowLogsOnceWithoutChangingDieStatus() {
        when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,1));
        assertThrows(BusinessException.class,()->service.borrowDie(1L,Map.of("borrower","借用甲","quantity",2)));
        verifyNoInteractions(db);
        when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,3));
        when(db.queryForObject(contains("engineering_resource_product_rel"),eq(Integer.class),any())).thenReturn(1);
        when(repository.borrow(eq(1L),eq("借用甲"),eq(1),isNull(),isNull(),isNull(),eq("登记员"))).thenReturn(7L);
        try(var actor=mockStatic(SecurityUtils.class)) {
            actor.when(SecurityUtils::getUsername).thenReturn("登记员");
            assertEquals(7L,service.borrowDie(1L,Map.of("borrower","借用甲","quantity",1)));
        }
        verify(db,times(1)).update(contains("INSERT INTO engineering_resource_maintenance"),eq("DIE"),eq(1L),eq("BORROW"),eq("AVAILABLE"),eq("AVAILABLE"),isNull(),isNull(),contains("使用记录#7"),eq("登记员"));
        verify(db,never()).update(contains("UPDATE engineering_die"),any(Object[].class));
    }

    @Test void unknownQuantityPreservesLegacyBorrowRuleWithoutUpdatingDieAndNonpositiveStockRejects() {
        for(int stock:List.of(0,-1)) {
            when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,stock));
            assertThrows(BusinessException.class,()->service.borrowDie(1L,Map.of("borrower","借用甲","quantity",1)));
        }
        when(repository.lockDie(1L)).thenReturn(die(DieStatus.AVAILABLE,null));
        when(db.queryForObject(contains("engineering_resource_product_rel"),eq(Integer.class),any())).thenReturn(1);
        when(repository.borrow(eq(1L),eq("借用甲"),eq(2),isNull(),isNull(),isNull(),eq("登记员"))).thenReturn(8L);
        try(var actor=mockStatic(SecurityUtils.class)) {
            actor.when(SecurityUtils::getUsername).thenReturn("登记员");
            assertEquals(8L,service.borrowDie(1L,Map.of("borrower","借用甲","quantity",2)));
        }
        verify(db,never()).update(contains("UPDATE engineering_die"),any(Object[].class));
    }

    @Nested
    @EnabledIfEnvironmentVariable(named="JJX_DIE_MYSQL_TEST",matches="1")
    class Mysql {
        SingleConnectionDataSource source;
        JdbcTemplate jdbc;
        EngineeringResourceService real;
        TransactionTemplate tx;
        org.mockito.MockedStatic<SecurityUtils> actor;
        @BeforeEach void open() throws Exception {
            source=new SingleConnectionDataSource(DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8",System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456")),true);
            jdbc=new JdbcTemplate(source);
            // 仅本连接临时表，无正式业务数据/表结构变更；事务回滚可验证实际写入原子性。
            jdbc.execute("CREATE TEMPORARY TABLE engineering_die(die_id BIGINT PRIMARY KEY,die_no VARCHAR(64),die_name VARCHAR(100),purpose VARCHAR(100),specification VARCHAR(100),version VARCHAR(30),location VARCHAR(100),status VARCHAR(24),quantity INT,del_flag VARCHAR(1) DEFAULT '0',update_by VARCHAR(64))");
            jdbc.execute("CREATE TEMPORARY TABLE engineering_die_usage(usage_id BIGINT AUTO_INCREMENT PRIMARY KEY,die_id BIGINT,borrower VARCHAR(64),borrow_time DATETIME,due_date DATE,return_time DATETIME,returner VARCHAR(64),quantity INT,order_no VARCHAR(50),remark VARCHAR(500),status VARCHAR(20),create_by VARCHAR(64),update_by VARCHAR(64),INDEX idx_die_status(die_id,status))");
            DieSetTestSchema.temporary(jdbc);
            jdbc.execute("CREATE TEMPORARY TABLE engineering_resource_maintenance(maintenance_id BIGINT AUTO_INCREMENT PRIMARY KEY,resource_type VARCHAR(20),resource_id BIGINT,action_type VARCHAR(20),before_status VARCHAR(20),after_status VARCHAR(20),successor_type VARCHAR(20),successor_id BIGINT,description VARCHAR(500),operator VARCHAR(64))");
            jdbc.execute("CREATE TEMPORARY TABLE engineering_resource_product_rel(rel_id BIGINT AUTO_INCREMENT PRIMARY KEY,resource_type VARCHAR(20),resource_id BIGINT,product_id BIGINT,machine_model VARCHAR(50),is_active INT)");
            jdbc.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,machine_model,is_active) VALUES('DIE',1,11,'P-011',1)");
            jdbc.update("INSERT INTO engineering_die(die_id,die_no,die_name,status,quantity) VALUES(1,'D1','刀模一','AVAILABLE',3)");
            real=new EngineeringResourceService(jdbc);ReflectionTestUtils.setField(real,"dieUsages",new EngineeringDieUsageRepository(jdbc));
            tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            actor=mockStatic(SecurityUtils.class);actor.when(SecurityUtils::getUsername).thenReturn("登记员");
        }
        @AfterEach void close(){if(actor!=null)actor.close();if(source!=null)source.destroy();}

        @Test void realBorrowBlocksMaintenanceReturnReleasesItAndEachEventHasOneHistory() {
            jdbc.update("UPDATE engineering_die SET quantity=1 WHERE die_id=1");
            assertThrows(BusinessException.class,()->tx.execute(s->real.borrowDie(1L,Map.of("borrower","借用甲","quantity",2))));
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_die_usage",Integer.class));
            jdbc.update("UPDATE engineering_die SET quantity=3 WHERE die_id=1");
            long id=tx.execute(s->real.borrowDie(1L,Map.of("borrower","借用甲","quantity",1,"dueDate","2026-12-05")));
            assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM engineering_die WHERE die_id=1",String.class));
            for(String action:List.of("REPAIR","STOP","REMAKE","SCRAP")) assertThrows(BusinessException.class,()->tx.execute(s->real.actOnDie(1L,Map.of("actionType",action,"newDieNo","D2"))));
            tx.execute(s->{real.returnDie(id);return null;});
            assertThrows(BusinessException.class,()->tx.execute(s->{real.returnDie(id);return null;}));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE action_type='BORROW'",Integer.class));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE action_type='RETURN'",Integer.class));
            tx.execute(s->real.actOnDie(1L,Map.of("actionType","REPAIR")));
            assertEquals("MAINTENANCE",jdbc.queryForObject("SELECT status FROM engineering_die WHERE die_id=1",String.class));
        }

        @Test void nullQuantityAllowsLegacyBorrowWithoutBackfillingHistoricalQuantity() {
            jdbc.update("UPDATE engineering_die SET quantity=NULL WHERE die_id=1");
            long id=tx.execute(s->real.borrowDie(1L,Map.of("borrower","借用甲","quantity",2)));
            assertNull(jdbc.queryForObject("SELECT quantity FROM engineering_die WHERE die_id=1",Integer.class));
            assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM engineering_die WHERE die_id=1",String.class));
            assertEquals(2,jdbc.queryForObject("SELECT quantity FROM engineering_die_usage WHERE usage_id=?",Integer.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE action_type='BORROW'",Integer.class));
        }

        @Test void failedHistoryWriteRollsBackBorrowAndReturnAndTerminalReturnIsRejected() {
            long id=tx.execute(s->real.borrowDie(1L,Map.of("borrower","借用甲")));
            jdbc.update("UPDATE engineering_die SET status='SCRAPPED' WHERE die_id=1");
            assertThrows(BusinessException.class,()->tx.execute(s->{real.returnDie(id);return null;}));
            jdbc.update("UPDATE engineering_die SET status='REPLACED' WHERE die_id=1");
            assertThrows(BusinessException.class,()->tx.execute(s->{real.returnDie(id);return null;}));
            jdbc.update("UPDATE engineering_die SET status='AVAILABLE' WHERE die_id=1");
            jdbc.execute("ALTER TABLE engineering_resource_maintenance ADD CONSTRAINT no_return CHECK(action_type<>'RETURN')");
            assertThrows(RuntimeException.class,()->tx.execute(s->{real.returnDie(id);return null;}));
            assertEquals("BORROWED",jdbc.queryForObject("SELECT status FROM engineering_die_usage WHERE usage_id=?",String.class,id));
            assertNull(jdbc.queryForObject("SELECT return_time FROM engineering_die_usage WHERE usage_id=?",java.sql.Timestamp.class,id));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance",Integer.class));
            jdbc.update("UPDATE engineering_die_usage SET status='RETURNED',return_time=NOW() WHERE usage_id=?",id);
            jdbc.update("DELETE FROM engineering_resource_maintenance"); // 仅本连接临时表夹具
            jdbc.execute("ALTER TABLE engineering_resource_maintenance ADD CONSTRAINT no_borrow CHECK(action_type<>'BORROW')");
            int before=jdbc.queryForObject("SELECT COUNT(*) FROM engineering_die_usage",Integer.class);
            assertThrows(RuntimeException.class,()->tx.execute(s->real.borrowDie(1L,Map.of("borrower","借用甲"))));
            assertEquals(before,jdbc.queryForObject("SELECT COUNT(*) FROM engineering_die_usage",Integer.class));
        }
    }
}
