package com.jjx.product.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.mapper.*;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实 MyBatis 批量 SQL + 隔离 H2；不代表生产库或页面运行态验证。 */
class ProductWorkSpecBatchStatusTest {
    JdbcTemplate db;
    SqlSession session;
    ProductWorkSpecMapper specs;
    ProductWorkSpecVersionMapper versions;
    ProductWorkSpecItemMapper items;
    ProductMapper products;
    ProductWorkSpecVersionService service;

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=false");
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.setEnvironment(new Environment("batch-status", new JdbcTransactionFactory(), ds));
        config.addInterceptor(new H2CharCastCompatibility());
        config.addMapper(ProductWorkSpecMapper.class);
        config.addMapper(ProductWorkSpecVersionMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true);
        session.getConnection(); // 持有连接，让内存库在 JdbcTemplate 调用之间保持存在。
        db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE product(product_id BIGINT PRIMARY KEY, work_spec_json VARCHAR(20000))");
        db.execute("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY, product_id BIGINT, "
                + "version_no VARCHAR(20), status VARCHAR(20), published_at TIMESTAMP, deleted TINYINT DEFAULT 0)");
        db.execute("CREATE TABLE product_work_spec_item(id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "spec_version_id BIGINT, resource_type VARCHAR(30), snapshot_json VARCHAR(20000))");
        specs = spy(session.getMapper(ProductWorkSpecMapper.class));
        versions = spy(session.getMapper(ProductWorkSpecVersionMapper.class));
        items = mock(ProductWorkSpecItemMapper.class);
        products = mock(ProductMapper.class);
        service = new ProductWorkSpecVersionService(specs, products, mock(SysAttachmentMapper.class),
                versions, items, mock(WorkSpecDocsetSnapshotService.class), mock(SysAttachmentRefMapper.class),
                new ObjectMapper(), mock(EngineeringRoutingItemMapper.class));
    }

    /** MySQL 的无长度 CHAR 保留全文；H2 会截为 1 字符，仅在测试执行前适配该方言差异。 */
    @Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
    public static class H2CharCastCompatibility implements Interceptor {
        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            var handler = (StatementHandler) invocation.getTarget();
            var bound = handler.getBoundSql();
            String sql = bound.getSql();
            String adapted = sql.replace("CAST(work_spec_json AS CHAR)", "CAST(work_spec_json AS VARCHAR)")
                    .replace("CAST(i.snapshot_json AS CHAR)", "CAST(i.snapshot_json AS VARCHAR)");
            if (!adapted.equals(sql)) {
                SystemMetaObject.forObject(bound).setValue("sql", adapted);
            }
            return invocation.proceed();
        }
    }

    @AfterEach
    void close() {
        session.close();
    }

    private void insert(long id, String raw) {
        db.update("INSERT INTO product VALUES (?, ?)", id, raw);
    }

    private void version(long productId, long versionId, String versionNo, String status,
                         String snapshot, LocalDateTime publishedAt, int deleted) {
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status,published_at,deleted) "
                + "VALUES(?,?,?,?,?,?)", versionId, productId, versionNo, status, publishedAt, deleted);
        db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) "
                + "VALUES(?, 'SPEC_JSON', ?)", versionId, snapshot);
    }

    private void published(long productId, long versionId, String versionNo, String snapshot,
                           LocalDateTime publishedAt) {
        version(productId, versionId, versionNo, "PUBLISHED", snapshot, publishedAt, 0);
    }

    @Test
    void publishedV1AndV2WithoutDraftUsesLatestAndDoesNotReportChanges() {
        String v1 = "{\"preparedById\":4,\"preparedByName\":\"旧版\",\"finalizedVersionId\":2}";
        String v2 = "{\"preparedById\":4,\"preparedByName\":\"新版\",\"finalizedVersionId\":3}";
        insert(4, v2);
        published(4, 2, "V1.0", v1, LocalDateTime.of(2026, 10, 1, 10, 0));
        published(4, 3, "V2.0", v2, LocalDateTime.of(2026, 11, 1, 10, 0));

        Map<String, Object> row = service.statuses(List.of(4L)).get(0);

        assertEquals(3L, row.get("latestVersionId"));
        assertEquals("V2.0", row.get("latestVersionNo"));
        assertEquals("新版", row.get("preparedByName"));
        assertEquals(3L, row.get("finalizedVersionId"));
        assertEquals(2L, ((Number) row.get("versionCount")).longValue());
        assertEquals(false, row.get("hasUnpublishedChanges"));
        verify(versions, times(1)).selectLatestPublishedBatch(List.of(4L));
        verify(versions, never()).selectLatestPublished(anyLong());
        verify(items, never()).selectByVersionId(any());
        verify(products, never()).selectBatchIds(any());
    }

    @Test
    void twentyProductsUseBatchQueriesAndLatestPublishedVersion() {
        List<Long> ids = LongStream.rangeClosed(1, 20).boxed().toList();
        for (long id : ids) {
            String raw = "{\"preparedById\":" + id + ",\"preparedByName\":\"工程" + id
                    + "\",\"finalizedVersionId\":" + (id + 100) + "}";
            insert(id, raw);
            published(id, id * 10 + 1, "V1.0", "{\"preparedById\":0}", LocalDateTime.of(2026, 10, 1, 10, 0));
            published(id, id * 10 + 2, "V2.0", raw, LocalDateTime.of(2026, 11, 1, 10, 0));
        }

        var rows = service.statuses(ids);

        assertEquals(20, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            long id = i + 1L;
            var row = rows.get(i);
            assertEquals(id, row.get("productId"));
            assertEquals(id, row.get("preparedById"));
            assertEquals("工程" + id, row.get("preparedByName"));
            assertEquals(id + 100, row.get("finalizedVersionId"));
            assertEquals(id * 10 + 2, row.get("latestVersionId"));
            assertEquals("V2.0", row.get("latestVersionNo"));
            assertEquals(2L, ((Number) row.get("versionCount")).longValue());
            assertEquals(false, row.get("hasUnpublishedChanges"));
        }
        verify(specs, times(1)).readBatch(ids);
        verify(specs, times(1)).readBatchDraftProductIds(ids);
        verify(versions, times(1)).selectLatestPublishedBatch(ids);
        verify(versions, times(1)).countPublishedByProductIds(ids);
        verify(versions, never()).selectLatestPublished(anyLong());
        verify(specs, never()).read(anyLong());
        verify(items, never()).selectByVersionId(any());
        verify(products, never()).selectBatchIds(any());
    }

    @Test
    void onlyProductsWithDraftOrPendingRowsCompareWorkingState() {
        String base1 = "{\"preparedById\":1,\"preparedByName\":\"甲\",\"finalizedVersionId\":10}";
        String draft1 = "{\"preparedById\":1,\"preparedByName\":\"甲\",\"finalizedVersionId\":10,"
                + "\"dieLocation\":\"A\"}";
        String base2 = "{\"preparedById\":2,\"preparedByName\":\"乙\",\"finalizedVersionId\":20}";
        insert(1, base1);
        insert(2, base2);
        published(1, 10, "V1.0", base1, LocalDateTime.of(2026, 10, 1, 10, 0));
        version(1, 11, "V2.0", "DRAFT", draft1, null, 0);
        published(2, 20, "V1.0", base2, LocalDateTime.of(2026, 10, 1, 10, 0));

        var rows = service.statuses(List.of(1L, 2L));

        assertEquals("V1.0", rows.get(0).get("latestVersionNo"));
        assertEquals(1L, ((Number) rows.get(0).get("versionCount")).longValue());
        assertEquals(true, rows.get(0).get("hasUnpublishedChanges"));
        assertEquals(false, rows.get(1).get("hasUnpublishedChanges"));
        assertEquals(1L, ((Number) rows.get(1).get("versionCount")).longValue());
    }

    @Test
    void missingNullBlankMalformedAndWrongTypesKeepFieldsEmpty() {
        insert(1, null);
        insert(2, " ");
        insert(3, "{broken");
        insert(4, "{}");
        insert(5, "{\"preparedById\":\"7\",\"preparedByName\":8,\"finalizedVersionId\":\"9\"}");
        published(3, 103, "V1.0", "{}", LocalDateTime.of(2026, 10, 20, 10, 0));
        // 6 不存在；7 为合法 JSON null；8 为非对象 JSON。
        insert(7, "null");
        insert(8, "[]");
        var ids = LongStream.rangeClosed(1, 8).boxed().toList();

        var rows = assertDoesNotThrow(() -> service.statuses(ids));

        assertEquals(8, rows.size());
        for (var row : rows) {
            for (String key : List.of("preparedById", "preparedByName", "finalizedVersionId")) {
                assertTrue(row.containsKey(key));
                assertNull(row.get(key));
            }
            assertEquals(false, row.get("hasUnpublishedChanges"));
        }
        assertEquals(103L, rows.get(2).get("latestVersionId"));
        assertNull(rows.get(5).get("latestVersionId"));
        assertEquals(0L, ((Number) rows.get(0).get("versionCount")).longValue());
        verify(specs).readBatch(ids);
        verify(specs, never()).read(anyLong());
    }

    @Test
    void emptyOrNullIdsDoNotQuery() {
        assertTrue(service.statuses(null).isEmpty());
        assertTrue(service.statuses(List.of()).isEmpty());
        assertTrue(service.statuses(Arrays.asList(null, null)).isEmpty());
        verifyNoInteractions(specs, versions, items, products);
    }

    @Test
    void nullIdsAreSkippedAndDuplicateOrderIsPreserved() {
        insert(1, "{\"preparedById\":7}");
        insert(2, "{\"preparedByName\":\"工程乙\"}");

        var rows = service.statuses(Arrays.asList(2L, null, 1L, 2L));

        assertEquals(List.of(2L, 1L, 2L), rows.stream().map(row -> row.get("productId")).toList());
        assertEquals("工程乙", rows.get(0).get("preparedByName"));
        assertNull(rows.get(0).get("preparedById"));
        assertEquals(7L, rows.get(1).get("preparedById"));
        assertNull(rows.get(1).get("preparedByName"));
        verify(specs).readBatch(List.of(2L, 1L));
        verify(specs, never()).read(anyLong());
    }
}
