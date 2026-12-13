package com.jjx.inventory.location;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.controller.InventoryStorageLocationController;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.dto.save.StorageLocationSaveDTO;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.InventoryStockMutationService;
import com.jjx.inventory.service.InventoryStorageLocationService;
import com.jjx.inventory.service.InventoryWarehouseService;
import com.jjx.system.mapper.SysOperLogMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * dev-20261213-016 标准建位受控：真 MySQL 会话临时表，正式库位/库存/流水均不写入，不启动服务。
 * 覆盖验收 a-e：标准段生成与父节点自动补齐、非标名称/伪造编码被拒、临时位独立编码、批量生成、反例。
 */
@EnabledIfEnvironmentVariable(named = "JJX_TEST_MYSQL", matches = "1")
class LocationStandardNamingMysqlTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private LocationHierarchyService service;
    private InventoryStorageLocationController controller;

    @BeforeEach void setup() throws Exception {
        ds = new SingleConnectionDataSource(source().getConnection(), true);
        jdbc = new JdbcTemplate(ds);
        for (String table : List.of("inventory_warehouse", "inventory_storage_location", "inventory_item",
                "inventory_stock_item", "inventory_stock", "inventory_transaction", "inventory_transfer_order",
                "inventory_transfer_item", "inventory_inbound_item", "inventory_outbound_item", "sys_oper_log")) temporary(table);
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,warehouse_type,code_prefix,status) "
                + "VALUES (1,'WH02','原料仓','normal','R','0'),(2,'WH01','成品仓','finished','F','0'),(3,'WH-TMP','未配置仓','normal',NULL,'0')");
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        for (Class<?> type : List.of(LocationHierarchyMapper.class, InventoryStorageLocationMapper.class,
                InventoryWarehouseMapper.class, InventoryStockItemMapper.class, InventoryItemMapper.class,
                InventoryTransactionMapper.class, InventoryStockMapper.class, InventoryTransferOrderMapper.class,
                InventoryTransferItemMapper.class, SysOperLogMapper.class)) configuration.addMapper(type);
        var bean = new MybatisSqlSessionFactoryBean();
        bean.setDataSource(ds); bean.setConfiguration(configuration); bean.setGlobalConfig(new GlobalConfig().setBanner(false));
        var session = new SqlSessionTemplate(bean.getObject());
        var queries = session.getMapper(LocationHierarchyMapper.class);
        var locations = session.getMapper(InventoryStorageLocationMapper.class);
        var warehouses = session.getMapper(InventoryWarehouseMapper.class);
        var items = session.getMapper(InventoryItemMapper.class);
        var policy = new LocationHierarchyPolicy(queries, locations, items);
        service = new LocationHierarchyService(queries, policy, locations, warehouses,
                session.getMapper(InventoryStockItemMapper.class), items, mock(InventoryStockMutationService.class),
                session.getMapper(InventoryTransferOrderMapper.class), session.getMapper(InventoryTransferItemMapper.class),
                mock(SysOperLogMapper.class), new ObjectMapper().findAndRegisterModules());
        controller = new InventoryStorageLocationController(mock(InventoryStorageLocationService.class),
                mock(InventoryWarehouseService.class), service);
    }
    @AfterEach void close() { if (ds != null) ds.destroy(); }

    private static DriverManagerDataSource source() {
        return new DriverManagerDataSource(
                System.getenv().getOrDefault("JJX_TEST_MYSQL_URL", "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"),
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456"));
    }
    private void temporary(String table) {
        String ddl = jdbc.queryForMap("SHOW CREATE TABLE " + table).get("Create Table").toString()
                .replaceFirst("CREATE TABLE", "CREATE TEMPORARY TABLE")
                .replaceAll("(?m)^\\s*CONSTRAINT[^\\n]*\\n", "").replaceAll(",\\s*\\) ENGINE", "\n) ENGINE");
        jdbc.execute(ddl);
    }
    private long count() { return jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location", Long.class); }
    private Map<String, Object> row(String code) {
        return jdbc.queryForMap("SELECT location_id,location_code,location_name,parent_id FROM inventory_storage_location WHERE location_code=?", code);
    }
    private InventoryStorageLocation draft(String name) {
        var node = new InventoryStorageLocation();
        node.setWarehouseId(1L);
        node.setLocationName(name);
        return node;
    }
    private StorageLocationSaveDTO form(String area, String shelf, String level, String cell) {
        var dto = new StorageLocationSaveDTO();
        dto.setWarehouseId(1L);
        dto.setAreaCode(area); dto.setShelfCode(shelf); dto.setLevelCode(level); dto.setPositionCode(cell);
        return dto;
    }

    /** a) 建 F区/01架/03层/02格 → 名称与编码按段生成，区/架/层节点自动存在。 */
    @Test void standardLeafGeneratesNameCodeAndAutoCreatesParents() {
        var leaf = service.saveNode(draft("F区-01架-03层-02格"), "test");
        assertEquals("F区-01架-03层-02格", leaf.getLocationName());
        assertEquals("RF-R01L03B02", leaf.getLocationCode());
        assertEquals(4, count());
        assertEquals("F区", row("RF").get("location_name"));
        assertEquals("F区-01架", row("RF-R01").get("location_name"));
        assertEquals("F区-01架-03层", row("RF-R01L03").get("location_name"));
        var areaId = ((Number) row("RF").get("location_id")).longValue();
        var shelfId = ((Number) row("RF-R01").get("location_id")).longValue();
        var levelId = ((Number) row("RF-R01L03").get("location_id")).longValue();
        assertEquals(areaId, ((Number) row("RF-R01").get("parent_id")).longValue());
        assertEquals(shelfId, ((Number) row("RF-R01L03").get("parent_id")).longValue());
        assertEquals(levelId, ((Number) row("RF-R01L03B02").get("parent_id")).longValue());
        assertEquals(leaf.getParentId(), levelId);
    }

    /** b) 非标准写法拒绝：手填口语名称、伪造编码都写不进去。 */
    @Test void rejectsNonStandardNameAndForgedCode() {
        assertThrows(BusinessException.class, () -> service.saveNode(draft("F区架一，三层-2格"), "test"));
        var forged = draft("F区-01架-03层-02格");
        forged.setLocationCode("RF-XXX");
        assertThrows(BusinessException.class, () -> service.saveNode(forged, "test"));
        var wrongPrefix = draft("F区");
        wrongPrefix.setLocationCode("FF");
        assertThrows(BusinessException.class, () -> service.saveNode(wrongPrefix, "test"));
        assertEquals(0, count());
    }

    /** e) 直接调接口（等价 POST）传非法编码/非标名称同样拒绝，不依赖页面。 */
    @Test void directControllerPostRejectsForgedCodeAndName() {
        var forgedCode = form("F", "01", "03", "02");
        forgedCode.setLocationCode("RF-XXX");
        var error = assertThrows(BusinessException.class, () -> controller.add(forgedCode));
        assertTrue(error.getMessage().contains("编码"));

        var forgedName = form("F", "01", "03", "02");
        forgedName.setLocationName("F区架一，三层-2格");
        assertThrows(BusinessException.class, () -> controller.add(forgedName));

        var badSegment = form("F", "01", "03", "2");
        assertThrows(BusinessException.class, () -> controller.add(badSegment));

        assertEquals(0, count());
    }

    /** c) 临时位独立通道：名称 印刷室 → 编码 RT-0001；名称超长或含 | 被拒。 */
    @Test void tempLocationUsesIndependentCodeChannel() {
        var temp = draft("印刷室");
        temp.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        var saved = service.saveNode(temp, "test");
        assertEquals("RT-0001", saved.getLocationCode());
        assertEquals("印刷室", saved.getLocationName());
        var second = draft("打包区");
        second.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        assertEquals("RT-0002", service.saveNode(second, "test").getLocationCode());

        var tooLong = draft("一二三四五六七八九十一二三四五六七八九十一");
        tooLong.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        assertThrows(BusinessException.class, () -> service.saveNode(tooLong, "test"));
        var pipe = draft("印刷|室");
        pipe.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        assertThrows(BusinessException.class, () -> service.saveNode(pipe, "test"));
        var tempWithCode = draft("临时");
        tempWithCode.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        tempWithCode.setLocationCode("RF-001");
        assertThrows(BusinessException.class, () -> service.saveNode(tempWithCode, "test"));
    }

    /** d) 批量生成 F区/01架/03层 格 1-20 → 一次 20 条，父节点不重复。 */
    @Test void batchGenerateCreatesCellsAndReusesParents() {
        var created = service.generate(1L, "F", "01", "03", 1, 20, "test");
        assertEquals(20, created.size());
        assertEquals(23, count());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location WHERE location_code='RF'", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location WHERE location_code='RF-R01'", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location WHERE location_code='RF-R01L03'", Integer.class).intValue());
        assertEquals("F区-01架-03层-01格", row("RF-R01L03B01").get("location_name"));
        assertEquals("F区-01架-03层-20格", row("RF-R01L03B20").get("location_name"));
        assertTrue(service.generate(1L, "F", "01", "03", 1, 20, "test").isEmpty());
        assertEquals(23, count());
    }

    /** 保留 004 规则：存量非标位置可继续维护其他属性，但不能借编辑改名绕过标准。 */
    @Test void legacyLocationKeepsEditableButCannotBeRenamed() {
        jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,location_code,location_name,location_type,status) VALUES (900,1,'MIG-900','F区|架一|二层','normal','0')");
        var legacy = service.tree(1L).getFirst();
        legacy.setRemark("旧位置备注");
        var saved = service.saveNode(legacy, "test");
        assertEquals("MIG-900", saved.getLocationCode());
        assertEquals("F区|架一|二层", saved.getLocationName());

        legacy.setLocationName("F区架一，三层-2格");
        assertThrows(BusinessException.class, () -> service.saveNode(legacy, "test"));
        assertEquals("F区|架一|二层", jdbc.queryForObject("SELECT location_name FROM inventory_storage_location WHERE location_id=900", String.class));
    }

    /** 仓库未配置用途码时不能生成标准编码，避免出现无前缀编码。 */
    @Test void warehouseWithoutPrefixCannotGenerateStandardCode() {
        var node = new InventoryStorageLocation();
        node.setWarehouseId(3L);
        node.setLocationName("A区");
        assertThrows(BusinessException.class, () -> service.saveNode(node, "test"));
        assertEquals(0, count());
    }
}
