package com.jjx.sales.service.impl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.sales.sampleengineering.SamplePlanSourceQuery;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SampleProductPlanQuantityTest {
    final ObjectMapper json=new ObjectMapper();
    final SamplePlanSourceQuery query=new SamplePlanSourceQuery(mock(JdbcTemplate.class),json);
    @Test void publishedSnapshotKeepsSourceQuantitiesAndNulls() throws Exception {
        var doc=json.readTree("""
          {"productId":20,"basis":{"bomId":30,"bomVersion":"B1","routingId":40,"routingVersion":"R1"},
           "bom":{"items":[{"materialName":"片","quantity":1,"baseQty":3,"moduleQty":4},{"materialName":"旧片","quantity":1}]},"routing":{"items":[]}}
          """);
        var plan=query.fromSnapshot(20,10,1,60,"V1",doc);
        assertTrue(plan.getEligible()); var rows=plan.getUnlinkedMaterials();
        assertEquals(3,rows.get(0).get("baseQty")); assertEquals(4,rows.get(0).get("moduleQty")); assertEquals(1,rows.get(0).get("qty"));
        assertTrue(rows.get(1).containsKey("baseQty")); assertNull(rows.get(1).get("baseQty")); assertNull(rows.get(1).get("moduleQty"));
    }
}
