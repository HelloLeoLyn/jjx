package com.jjx.engineering.printing.search;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.PrintingNumberService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;
/** 连接内临时表遮蔽正式表，验证现用查询及编号；不写正式业务表。 */
@EnabledIfEnvironmentVariable(named="JJX_FILM_LIFECYCLE_MYSQL_TEST",matches="1")
class PrintPlateSearchTest {
    SingleConnectionDataSource ds;JdbcTemplate db;PrintSearchService service;TransactionTemplate tx;
    @BeforeEach void setup() throws Exception {
        ds=new SingleConnectionDataSource(DriverManager.getConnection(
            "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456")),true);
        db=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute("CREATE TEMPORARY TABLE engineering_screen_frame(frame_id BIGINT PRIMARY KEY,frame_no VARCHAR(80),frame_type VARCHAR(80),status VARCHAR(20),del_flag CHAR(1))");
        db.execute("CREATE TEMPORARY TABLE print_frame_stretch(stretch_id BIGINT PRIMARY KEY,frame_id BIGINT,stretch_time DATETIME(3),material VARCHAR(100),mesh INT,tension_n_cm DECIMAL(8,2),qualified TINYINT(1),end_time DATETIME(3))");
        db.execute("CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY KEY,plate_no VARCHAR(80),frame_id BIGINT,stretch_id BIGINT,status VARCHAR(20),position VARCHAR(80),sources_json JSON,layout VARCHAR(100),washed_time DATETIME(3),v2_registered INT,version_id BIGINT)");
        db.execute("CREATE TEMPORARY TABLE sys_number_sequence(sequence_key VARCHAR(100),period_key VARCHAR(20),current_value BIGINT,create_time DATETIME,update_time DATETIME,PRIMARY KEY(sequence_key,period_key))");
        db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,image_file_id BIGINT)");
        db.update("INSERT INTO style VALUES(9,501)");
        db.update("INSERT INTO engineering_screen_frame VALUES(1,'F1','A','READY','0'),(2,'F2','A','MAINTENANCE','0')");
        db.update("INSERT INTO print_frame_stretch VALUES(10,1,NOW(),'PET',200,22.5,1,NULL),(20,2,NOW(),'PET',200,22.5,1,NULL)");
        db.update("INSERT INTO engineering_screen_plate VALUES(100,'P100',1,10,'RELEASED','正面','[{\"model\":\"FILM\",\"filmId\":8,\"filmNo\":\"FL8\",\"styles\":[{\"styleId\":9}]}]','双拼',NULL,1,NULL),(200,'P200',2,20,'RELEASED','正面','[{\"model\":\"FILM\"}]',NULL,NULL,1,NULL),(300,'旧版',1,10,'RELEASED','正面','[{\"versionId\":7}]',NULL,NULL,1,7)");
        service=new PrintSearchService(new PrintSearchQuery(db));
    }
    @AfterEach void close(){if(ds!=null)ds.destroy();}
    @Test void currentDetailsUseOnlyNewTablesAndKeepPhysicalParameters() {
        var row=service.plateDetails(100);
        assertEquals("FILM",row.getModel());assertEquals("F1",row.getFrameNo());assertEquals(200,row.getMesh());
        assertEquals("PET",row.getStretchMaterial());assertEquals("双拼",row.getLayout());assertTrue(row.getAvailability());
        assertNull(row.getVersionId());assertTrue(row.getSourcesJson().contains("FL8"));
        assertEquals(501L,row.getStyleImages().get(9L));
    }
    @Test void currentSearchPagesAndMatchesFrameNumber() {
        var option=new PrintSearchOption();option.setQ("F1");option.setScene("PLATE");option.setPageSize(1);
        var page=service.search(option);assertEquals(1,page.getTotal());assertEquals(100L,page.getRecords().getFirst().getPlateId());
        option.setPageNum(2);assertTrue(service.search(option).getRecords().isEmpty());
    }
    @Test void genericSearchPreservesFrameSelection() {
        var option=new PrintSearchOption();option.setQ("F");option.setPageSize(1);
        var page=service.search(option);assertEquals(2,page.getTotal());assertEquals("FRAME",page.getRecords().getFirst().getModel());
        option.setPageNum(2);assertEquals(1L,service.search(option).getRecords().getFirst().getFrameId());
    }
    @Test void unavailableAndWashedPlateIsNeverPresentedAsAvailable() {
        assertFalse(service.plateDetails(200).getAvailability());
        db.update("UPDATE engineering_screen_plate SET washed_time=NOW() WHERE plate_id=100");
        assertFalse(service.plateDetails(100).getAvailability());
    }
    @Test void oldAddressesRetireWithoutReadingMissingOldTables() {
        assertThrows(BusinessException.class,()->service.plate(300));
        assertThrows(BusinessException.class,()->service.platesByStyle(7,"S",1,10));
        assertThrows(BusinessException.class,()->service.plateDetails(300));
    }
    @Test void productionContextCannotFallBackToGenericSearch() {
        var option=new PrintSearchOption();option.setQ("F");option.setScene("PRODUCTION");
        assertThrows(BusinessException.class,()->service.search(option));
    }
    @Test void productionSearchKeepsFrozenFilmScopeAndPagination() {
        var use=org.mockito.Mockito.mock(com.jjx.production.printing.PrintUseService.class);
        var bindings=org.mockito.Mockito.mock(com.jjx.engineering.printing.film.FilmEngineeringService.class);
        var plates=org.mockito.Mockito.mock(com.jjx.engineering.printing.film.FilmPlateService.class);
        var screens=org.mockito.Mockito.mock(com.jjx.engineering.printing.screen.ScreenService.class);
        var snapshot=new ObjectMapper().createObjectNode().put("filmNo","FL8");
        var requirements=new ObjectMapper().createObjectNode();
        org.mockito.Mockito.when(use.requireExecutionPlan(99)).thenReturn(new com.jjx.production.printing.PrintUseService.Plan(null,100L,"{}",8L,"frozen"));
        org.mockito.Mockito.when(bindings.frozen(8,"frozen")).thenReturn(snapshot);
        org.mockito.Mockito.when(screens.validateRequirements("{}")).thenReturn(requirements);
        org.mockito.Mockito.when(plates.candidates(snapshot,requirements)).thenReturn(java.util.List.of(java.util.Map.of("plateId",100L,"plateNo","P100","frameId",1L,"frameNo","F1")));
        org.springframework.test.util.ReflectionTestUtils.setField(service,"printUse",use);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmBindings",bindings);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmPlates",plates);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"screens",screens);
        var option=new PrintSearchOption();option.setQ("FL8");option.setScene("PRODUCTION");option.setExecutionId(99L);
        assertEquals(8L,service.search(option).getRecords().getFirst().getFilmId());
        option.setPageNum(2);assertTrue(service.search(option).getRecords().isEmpty());
    }
    @Test void numberingIsMonotonicAndRollsBackWithBusiness() {
        var numbers=new PrintingNumberService(new com.jjx.engineering.printing.PrintingNumberRepository(db));
        assertEquals("F1-BW-001",tx.execute(status->numbers.next("BW","F1")));
        assertThrows(IllegalStateException.class,()->tx.execute(status->{numbers.next("BW","F1");throw new IllegalStateException("rollback");}));
        assertEquals("F1-BW-002",tx.execute(status->numbers.next("BW","F1")));
        assertThrows(BusinessException.class,()->tx.execute(status->numbers.next("BW","")));
    }
}
