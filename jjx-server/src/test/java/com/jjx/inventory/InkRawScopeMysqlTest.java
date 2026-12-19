package com.jjx.inventory;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.jjx.inventory.converter.MaterialConverter;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.dto.query.StockQueryDTO;
import com.jjx.inventory.dto.vo.StockVO;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryStockReadMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeService;
import com.jjx.inventory.service.InventoryMaterialCategoryService;
import com.jjx.inventory.service.InventoryMaterialService;
import com.jjx.inventory.service.impl.InventoryMaterialServiceImpl;
import com.jjx.inventory.service.impl.InventoryStockQueryService;
import com.jjx.system.service.ISysTagService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mapstruct.factory.Mappers;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 真实 MySQL 独立临时测试库（用完即删）：验证油墨范围过滤只返回 materialMeta=INK 的物料/库存与 WH-INK 仓库，
 * 且库存入口（默认范围）查询结果不受影响；不迁移目标库、不改持久业务行、不启动服务。
 * 说明：库存即时查询同一条 SQL 会重复引用 inventory_stock_item / inventory_material，MySQL 禁止同一查询
 * 重复引用会话临时表；故使用唯一命名的临时测试库 + 同结构表，测试结束 DROP DATABASE，隔离效果等同临时表。
 */
@EnabledIfEnvironmentVariable(named = "JJX_TEST_MYSQL", matches = "1")
class InkRawScopeMysqlTest {

    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;
    private InventoryMaterialService materialService;
    private InventoryStockQueryService stockService;
    private InventoryScopeService scopeService;
    private String testDatabase;

    @BeforeEach
    void setup() throws Exception {
        DriverManagerDataSource source = new DriverManagerDataSource(
                System.getenv().getOrDefault("JJX_TEST_MYSQL_URL",
                        "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"),
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456"));
        dataSource = new SingleConnectionDataSource(source.getConnection(), true);
        jdbc = new JdbcTemplate(dataSource);
        String baseDatabase = jdbc.queryForObject("SELECT DATABASE()", String.class);
        testDatabase = "jjx_ink_scope_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.execute("CREATE DATABASE `" + testDatabase + "`");
        for (String table : List.of("inventory_material", "inventory_item", "inventory_stock", "inventory_stock_item")) {
            jdbc.execute("CREATE TABLE `" + testDatabase + "`.`" + table + "` LIKE `" + baseDatabase + "`.`" + table + "`");
        }
        jdbc.execute("USE `" + testDatabase + "`");

        jdbc.update("INSERT INTO inventory_material(material_id,material_code,material_name,material_meta,status,unit,category_id) "
                + "VALUES (901,'SK-PET-RAW','PET原料','PET',1,'KG',NULL),(902,'SK-INK-RAW','油墨原料A','INK',1,'G',NULL)");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,item_code,item_name,unit) "
                + "VALUES (901,'MATERIAL',901,'SK-PET-RAW','PET原料','KG'),"
                + "(902,'MATERIAL',902,'SK-INK-RAW','油墨原料A','G')");
        jdbc.update("INSERT INTO inventory_stock(stock_id,inventory_item_id,material_id,material_code,material_name,last_update_time) "
                + "VALUES (901,901,901,'SK-PET-RAW','PET原料',CURRENT_TIMESTAMP),"
                + "(902,902,902,'SK-INK-RAW','油墨原料A',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO inventory_stock_item(item_id,inventory_item_id,warehouse_id,status,quantity,reserved_quantity,unit_cost,last_inbound_time,create_time,material_code,material_name,batch_no) "
                + "VALUES (901,901,2,1,5,0,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'SK-PET-RAW','PET原料','B901'),"
                + "(902,901,1,1,7,0,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'SK-PET-RAW','PET原料','B902'),"
                + "(903,902,3,1,3,0,1,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'SK-INK-RAW','油墨原料A','B903')");

        MybatisConfiguration config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(InventoryStockReadMapper.class);
        config.addMapper(InventoryMaterialMapper.class);
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
        bean.setDataSource(dataSource);
        bean.setConfiguration(config);
        bean.setPlugins(interceptor);
        SqlSessionTemplate session = new SqlSessionTemplate(bean.getObject());

        InventoryMaterialCategoryService categories = mock(InventoryMaterialCategoryService.class);
        when(categories.listByIds(any())).thenReturn(List.of());
        ISysTagService tags = mock(ISysTagService.class);
        when(tags.resolveBizIdsFilter(anyString(), any(), any())).thenReturn(null);
        when(tags.getBizTags(anyString(), any())).thenReturn(List.of());
        InventoryMaterialMapper materialMapper = session.getMapper(InventoryMaterialMapper.class);
        materialService = new InventoryMaterialServiceImpl(materialMapper, categories, null, null, null,
                Mappers.getMapper(MaterialConverter.class), null, null, null, null, tags);
        stockService = new InventoryStockQueryService(session.getMapper(InventoryStockReadMapper.class), materialService);

        InventoryWarehouseMapper warehouses = mock(InventoryWarehouseMapper.class);
        when(warehouses.selectWarehouseIdByCode("WH-INK")).thenReturn(3L);
        scopeService = new InventoryScopeService(warehouses, materialMapper, mock(InventoryItemMapper.class));
    }

    @AfterEach
    void close() {
        try {
            if (jdbc != null && testDatabase != null) {
                jdbc.execute("DROP DATABASE IF EXISTS `" + testDatabase + "`");
            }
        } finally {
            if (dataSource != null) {
                dataSource.destroy();
            }
        }
    }

    @Test
    void inkMaterialPageForcesInkAndInventoryDefaultIsUnchanged() {
        MaterialQueryDTO inkQuery = new MaterialQueryDTO();
        inkQuery.setPageNum(1);
        inkQuery.setPageSize(10);
        inkQuery.setMaterialMeta("PET"); // 前端篡改材质：服务端范围策略必须覆盖为 INK
        scopeService.apply(inkQuery, InventoryScope.INK);
        var inkPage = materialService.pageQuery(inkQuery);
        assertEquals(1, inkPage.getTotal());
        assertEquals(1, inkPage.getRecords().size());
        assertEquals("INK", inkPage.getRecords().get(0).getMaterialMeta());
        assertEquals("油墨原料A", inkPage.getRecords().get(0).getMaterialName());

        MaterialQueryDTO inventoryQuery = new MaterialQueryDTO();
        inventoryQuery.setPageNum(1);
        inventoryQuery.setPageSize(10);
        var inventoryPage = materialService.pageQuery(inventoryQuery);
        assertEquals(2, inventoryPage.getTotal(), "库存入口默认查询不加 INK 过滤");
    }

    @Test
    void inkStockListAndSummaryOnlyReturnInkInRawWarehouse() {
        StockQueryDTO inkQuery = new StockQueryDTO();
        inkQuery.setPageNum(1);
        inkQuery.setPageSize(10);
        inkQuery.setWarehouseId(1L); // 前端篡改仓库：服务端范围策略必须覆盖为 WH-INK
        inkQuery.setMaterialMeta("PET");
        inkQuery.setItemType("PRODUCT");
        scopeService.apply(inkQuery, InventoryScope.INK);

        var page = stockService.page(inkQuery);
        assertEquals(1, page.getTotal());
        List<StockVO> rows = page.getRecords();
        assertEquals(1, rows.size());
        assertEquals(902L, rows.get(0).getMaterialId());
        assertEquals("SK-INK-RAW", rows.get(0).getMaterialCode());

        var summary = stockService.summary(inkQuery);
        assertEquals(1, summary.getMaterialCount());
        assertEquals(0, new BigDecimal("3").compareTo(summary.getTotalQuantity()));

        StockQueryDTO inventoryQuery = new StockQueryDTO();
        inventoryQuery.setPageNum(1);
        inventoryQuery.setPageSize(10);
        assertEquals(2, stockService.page(inventoryQuery).getTotal(), "库存入口默认查询不加 INK/WH-INK 过滤");
    }
}
