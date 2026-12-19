package com.jjx.inventory;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.jjx.inventory.converter.MaterialConverter;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeService;
import com.jjx.inventory.service.InventoryMaterialCategoryService;
import com.jjx.inventory.service.InventoryMaterialService;
import com.jjx.inventory.service.impl.InventoryMaterialServiceImpl;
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

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 真实 MySQL 独立临时测试库（用完即删）：验证库存物料管理列表 excludeInk 过滤在分页/关键词/分类/导出均生效，
 * 物料 meta 为空的行保留，公共查询与油墨 scope 的默认行为不变；不迁移目标库、不改持久业务行、不启动服务。
 */
@EnabledIfEnvironmentVariable(named = "JJX_TEST_MYSQL", matches = "1")
class MaterialExcludeInkMysqlTest {

    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;
    private InventoryMaterialService materialService;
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
        testDatabase = "jjx_exclude_ink_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbc.execute("CREATE DATABASE `" + testDatabase + "`");
        for (String table : List.of("inventory_material", "inventory_material_category")) {
            jdbc.execute("CREATE TABLE `" + testDatabase + "`.`" + table + "` LIKE `" + baseDatabase + "`.`" + table + "`");
        }
        jdbc.execute("USE `" + testDatabase + "`");

        jdbc.update("INSERT INTO inventory_material_category(category_id,category_code,category_name,parent_id,"
                + "category_level,category_path,name_path,status) VALUES "
                + "(31,'RAW_INK','油墨',0,2,NULL,NULL,'0'),(18,'RAW_PC','PC',0,3,NULL,NULL,'0')");
        for (int i = 1; i <= 16; i++) {
            String meta = i <= 4 ? "INK" : i <= 8 ? null : i <= 12 ? "PET" : "PAPER";
            Long categoryId = i <= 4 ? 31L : 18L;
            String name = i <= 4 ? "油墨原料" + i : i <= 8 ? "未分类原料" + i : i <= 12 ? "PET原料" + i : "纸张原料" + i;
            jdbc.update("INSERT INTO inventory_material(material_id,material_code,material_name,material_meta,"
                    + "status,unit,category_id,create_time) VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP)",
                    900 + i, "SK" + i, name, meta, 1, "KG", categoryId);
        }

        MybatisConfiguration config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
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
        InventoryMaterialCategory inkCategory = new InventoryMaterialCategory();
        inkCategory.setCategoryId(31L);
        InventoryMaterialCategory pcCategory = new InventoryMaterialCategory();
        pcCategory.setCategoryId(18L);
        when(categories.getById(31L)).thenReturn(inkCategory);
        when(categories.getById(18L)).thenReturn(pcCategory);
        ISysTagService tags = mock(ISysTagService.class);
        when(tags.resolveBizIdsFilter(anyString(), any(), any())).thenReturn(null);
        when(tags.getBizTags(anyString(), any())).thenReturn(List.of());
        InventoryMaterialMapper materialMapper = session.getMapper(InventoryMaterialMapper.class);
        materialService = new InventoryMaterialServiceImpl(materialMapper, categories, null, null, null,
                Mappers.getMapper(MaterialConverter.class), null, null, null, null, tags);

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
    void inventoryPageExcludesInkBeforePaginationAndKeepsTotal() {
        MaterialQueryDTO query = new MaterialQueryDTO();
        query.setExcludeInk(true);
        query.setPageNum(1);
        query.setPageSize(5);
        var first = materialService.pageQuery(query);
        assertEquals(12, first.getTotal(), "排除油墨后总数应为 12");
        assertEquals(5, first.getRecords().size());
        assertTrue(first.getRecords().stream().noneMatch(row -> "INK".equals(row.getMaterialMeta())));

        query.setPageNum(3);
        var last = materialService.pageQuery(query);
        assertEquals(12, last.getTotal(), "翻页后总数仍按过滤后的结果计算");
        assertEquals(2, last.getRecords().size());

        query.setPageNum(1);
        query.setPageSize(50);
        var all = materialService.pageQuery(query);
        assertEquals(12, all.getRecords().size());
        assertTrue(all.getRecords().stream().noneMatch(row -> "INK".equals(row.getMaterialMeta())));
        assertEquals(4, all.getRecords().stream().filter(row -> row.getMaterialMeta() == null).count(),
                "material_meta 为空的物料必须保留");
    }

    @Test
    void defaultQueryAndPublicSearchStillSeeInk() {
        MaterialQueryDTO all = new MaterialQueryDTO();
        all.setPageNum(1);
        all.setPageSize(50);
        assertEquals(16, materialService.pageQuery(all).getTotal(), "未传 excludeInk 的调用方默认行为不变");

        MaterialQueryDTO search = new MaterialQueryDTO();
        search.setPageNum(1);
        search.setPageSize(50);
        var page = materialService.search(search);
        assertEquals(16, page.getTotal());
        assertTrue(page.getRecords().stream().anyMatch(row -> "INK".equals(row.getMaterialMeta())),
                "公共 search 不传 excludeInk 时仍可搜到油墨");
    }

    @Test
    void inkScopeStillReturnsOnlyInk() {
        MaterialQueryDTO ink = new MaterialQueryDTO();
        ink.setPageNum(1);
        ink.setPageSize(50);
        ink.setMaterialMeta("PET");
        scopeService.apply(ink, InventoryScope.INK);
        var page = materialService.pageQuery(ink);
        assertEquals(4, page.getTotal());
        assertEquals(4, page.getRecords().size());
        assertTrue(page.getRecords().stream().allMatch(row -> "INK".equals(row.getMaterialMeta())));
    }

    @Test
    void keywordAndCategoryFiltersRespectExcludeInk() {
        MaterialQueryDTO keywordInk = new MaterialQueryDTO();
        keywordInk.setExcludeInk(true);
        keywordInk.setKeyword("油墨");
        keywordInk.setPageNum(1);
        keywordInk.setPageSize(50);
        assertEquals(0, materialService.pageQuery(keywordInk).getTotal(), "关键词命中油墨也不能突破排除");

        MaterialQueryDTO keywordPet = new MaterialQueryDTO();
        keywordPet.setExcludeInk(true);
        keywordPet.setKeyword("PET");
        keywordPet.setPageNum(1);
        keywordPet.setPageSize(50);
        assertEquals(4, materialService.pageQuery(keywordPet).getTotal());

        MaterialQueryDTO categoryInk = new MaterialQueryDTO();
        categoryInk.setExcludeInk(true);
        categoryInk.setCategoryId(31L);
        categoryInk.setPageNum(1);
        categoryInk.setPageSize(50);
        assertEquals(0, materialService.pageQuery(categoryInk).getTotal(), "选择油墨品类也不能查出油墨");

        MaterialQueryDTO categoryPc = new MaterialQueryDTO();
        categoryPc.setExcludeInk(true);
        categoryPc.setCategoryId(18L);
        categoryPc.setPageNum(1);
        categoryPc.setPageSize(50);
        assertEquals(12, materialService.pageQuery(categoryPc).getTotal());
    }

    @Test
    void exportQueryExcludesInk() {
        MaterialQueryDTO query = new MaterialQueryDTO();
        query.setExcludeInk(true);
        List<InventoryMaterial> rows = materialService.selectEntities(query);
        assertEquals(12, rows.size());
        assertTrue(rows.stream().noneMatch(row -> "INK".equals(row.getMaterialMeta())));
    }
}
