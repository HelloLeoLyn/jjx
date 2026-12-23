package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import java.sql.DriverManager;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class FilmStyleCopySummaryMysqlTest {
    @Test @EnabledIfEnvironmentVariable(named="JJX_STYLE_DETAIL_MYSQL",matches="1")
    void deduplicatesDirectSharedAndPendingCopiesAndDoesNotTreatPendingAsAvailable() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true","root","123456")) {
            var db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,co_plate_group_id BIGINT) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE film_copy(copy_id BIGINT PRIMARY KEY,status VARCHAR(24)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,PRIMARY KEY(copy_id,style_id)) ENGINE=InnoDB");
            db.update("INSERT INTO style VALUES(1,7),(2,7),(3,NULL),(4,NULL),(5,7)");
            db.update("INSERT INTO film_copy VALUES(10,'AVAILABLE'),(11,'AVAILABLE'),(12,'REQUESTED'),(13,'ISSUED'),(14,'ARCHIVED'),(15,'CANCELLED'),(16,'REMAINING'),(17,'REQUESTED'),(18,'ISSUED')");
            db.update("INSERT INTO film_copy_style VALUES(10,1),(10,2),(11,2),(12,1),(12,2),(13,2),(14,1),(15,2),(16,2),(17,3),(18,3)");
            var query=new FilmLedgerQuery(db);
            ReflectionTestUtils.setField(query,"coPlateQuery",new FilmStyleCoPlateQuery(db));
            var ids=List.of(1L,2L,3L,4L,5L);
            var rows=query.styleCopySummaries(ids);
            var direct=rows.get(1L);
            assertEquals(2,direct.availableCopyCount());assertEquals(1,direct.directCopyCount());assertEquals(1,direct.sharedCopyCount());
            assertEquals(1,direct.pendingIssueCount());assertEquals(1,direct.pendingReceiveCount());
            assertEquals(FilmLedgerQuery.CopyAvailability.DIRECT,direct.availability());
            assertEquals(2,rows.get(2L).directCopyCount());assertEquals(0,rows.get(2L).sharedCopyCount());
            var shared=rows.get(5L);
            assertEquals(FilmLedgerQuery.CopyAvailability.SHARED,shared.availability());
            assertEquals(0,shared.directCopyCount());assertEquals(2,shared.sharedCopyCount());
            var pending=rows.get(3L);
            assertEquals(0,pending.availableCopyCount());assertEquals(1,pending.pendingIssueCount());assertEquals(1,pending.pendingReceiveCount());
            assertEquals(FilmLedgerQuery.CopyAvailability.MISSING,pending.availability());
            assertEquals(FilmLedgerQuery.StyleCopySummary.EMPTY,rows.get(4L));
            var oldCounts=query.availableCopyCounts(ids);
            ids.forEach(id->assertEquals(rows.get(id).availableCopyCount(),oldCounts.get(id)));
            assertEquals(11,db.queryForObject("SELECT COUNT(*) FROM film_copy_style",Integer.class));
            String json=new ObjectMapper().writeValueAsString(shared);
            assertTrue(json.contains("\"availability\":\"SHARED\""));
            assertTrue(json.contains("\"pendingIssueCount\":1"));
        }
    }
}
