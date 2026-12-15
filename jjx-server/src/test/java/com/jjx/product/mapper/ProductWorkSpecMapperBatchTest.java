package com.jjx.product.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 工程规范列表批量查询 SQL（任务码 dev-20261215-001）；H2 隔离验证，不代表生产库或页面运行态。 */
class ProductWorkSpecMapperBatchTest {
    JdbcTemplate db;
    SqlSession session;
    ProductWorkSpecMapper specs;
    ProductWorkSpecVersionMapper versions;

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=false");
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.setEnvironment(new Environment("ws-batch-mapper", new JdbcTransactionFactory(), ds));
        config.addInterceptor(new H2CharCastCompatibility());
        config.addMapper(ProductWorkSpecMapper.class);
        config.addMapper(ProductWorkSpecVersionMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession(true);
        session.getConnection();
        db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE product(product_id BIGINT PRIMARY KEY, work_spec_json VARCHAR(20000))");
        db.execute("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY, product_id BIGINT, "
                + "version_no VARCHAR(20), status VARCHAR(20), published_at TIMESTAMP, deleted TINYINT DEFAULT 0)");
        db.execute("CREATE TABLE product_work_spec_item(id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                + "spec_version_id BIGINT, resource_type VARCHAR(30), snapshot_json VARCHAR(20000))");
        specs = session.getMapper(ProductWorkSpecMapper.class);
        versions = session.getMapper(ProductWorkSpecVersionMapper.class);
    }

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

    private void version(long productId, long versionId, String versionNo, String status,
                         String snapshot, LocalDateTime publishedAt, int deleted) {
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status,published_at,deleted) "
                + "VALUES(?,?,?,?,?,?)", versionId, productId, versionNo, status, publishedAt, deleted);
        db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) "
                + "VALUES(?, 'SPEC_JSON', ?)", versionId, snapshot);
    }

    private Map<Long, ProductWorkSpecVersion> byProduct(List<ProductWorkSpecVersion> rows) {
        Map<Long, ProductWorkSpecVersion> out = new HashMap<>();
        for (ProductWorkSpecVersion row : rows) out.put(row.getProductId(), row);
        return out;
    }

    private Map<Long, String> snapshots(List<Map<String, Object>> rows) {
        Map<Long, String> out = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Long id = row.get("productId") instanceof Number n ? n.longValue()
                    : row.get("PRODUCTID") instanceof Number n ? n.longValue() : null;
            Object value = row.get("workSpecJson") != null ? row.get("workSpecJson") : row.get("WORKSPECJSON");
            if (id != null && value != null) out.put(id, String.valueOf(value));
        }
        return out;
    }

    @Test
    void batchLatestAndVersionCountsMatchPerProductQueries() {
        db.update("INSERT INTO product VALUES (1, NULL)");
        db.update("INSERT INTO product VALUES (2, NULL)");
        db.update("INSERT INTO product VALUES (3, NULL)");
        // 产品1：V1.0/V2.0 都 PUBLISHED，最新为 V2.0。
        version(1, 10, "V1.0", "PUBLISHED", "{\"v\":1}", LocalDateTime.of(2026, 10, 1, 10, 0), 0);
        version(1, 11, "V2.0", "PUBLISHED", "{\"v\":2}", LocalDateTime.of(2026, 11, 1, 10, 0), 0);
        // 产品2：停用版和已删除版不参与最新/计数，草稿也不计入已发布版本数。
        version(2, 20, "V1.0", "PUBLISHED", "{\"p\":2}", LocalDateTime.of(2026, 10, 1, 10, 0), 0);
        version(2, 21, "V2.0", "RETIRED", "{\"p\":2,\"retired\":true}", LocalDateTime.of(2026, 12, 1, 10, 0), 0);
        version(2, 22, "V3.0", "PUBLISHED", "{\"p\":2,\"deleted\":true}", LocalDateTime.of(2027, 1, 1, 10, 0), 1);
        version(2, 23, "V4.0", "DRAFT", "{\"p\":2,\"draft\":true}", null, 0);
        List<Long> ids = List.of(1L, 2L, 3L);

        var latest = byProduct(versions.selectLatestPublishedBatch(ids));

        assertEquals(2, latest.size());
        assertEquals("V2.0", latest.get(1L).getVersionNo());
        assertEquals(11L, latest.get(1L).getId());
        assertEquals("V1.0", latest.get(2L).getVersionNo());
        assertEquals(20L, latest.get(2L).getId());
        for (Long id : ids) {
            ProductWorkSpecVersion single = versions.selectLatestPublished(id);
            ProductWorkSpecVersion batch = latest.get(id);
            assertEquals(single == null ? null : single.getId(), batch == null ? null : batch.getId(), "product " + id);
            assertEquals(single == null ? null : single.getVersionNo(),
                    batch == null ? null : batch.getVersionNo(), "product " + id);
        }

        Map<Long, Long> counts = new HashMap<>();
        for (Map<String, Object> row : versions.countPublishedByProductIds(ids)) {
            Long id = row.get("productId") instanceof Number n ? n.longValue()
                    : row.get("PRODUCTID") instanceof Number n ? n.longValue() : null;
            Long count = row.get("versionCount") instanceof Number n ? n.longValue()
                    : row.get("VERSIONCOUNT") instanceof Number n ? n.longValue() : null;
            if (id != null && count != null) counts.put(id, count);
        }
        assertEquals(2L, counts.getOrDefault(1L, 0L));
        assertEquals(1L, counts.getOrDefault(2L, 0L));
        assertEquals(0L, counts.getOrDefault(3L, 0L));
    }

    @Test
    void readBatchPublishedReturnsLatestOnlyAndReadBatchPrefersDraft() {
        db.update("INSERT INTO product VALUES (1, '{\"legacy\":1}')");
        db.update("INSERT INTO product VALUES (2, '{\"legacy\":2}')");
        version(1, 10, "V1.0", "PUBLISHED", "{\"v\":1}", LocalDateTime.of(2026, 10, 1, 10, 0), 0);
        version(1, 11, "V2.0", "PUBLISHED", "{\"v\":2}", LocalDateTime.of(2026, 11, 1, 10, 0), 0);
        version(2, 20, "V1.0", "PUBLISHED", "{\"p\":2}", LocalDateTime.of(2026, 10, 1, 10, 0), 0);
        version(2, 21, "V2.0", "DRAFT", "{\"p\":2,\"draft\":true}", null, 0);
        List<Long> ids = List.of(1L, 2L);

        Map<Long, String> published = snapshots(specs.readBatchPublished(ids));

        assertEquals("{\"v\":2}", published.get(1L));
        assertEquals("{\"p\":2}", published.get(2L));

        Map<Long, String> batch = snapshots(specs.readBatch(ids));
        assertEquals("{\"v\":2}", batch.get(1L));
        assertEquals("{\"p\":2,\"draft\":true}", batch.get(2L));
        assertEquals(List.of(2L), specs.readBatchDraftProductIds(ids));
    }
}
