package com.jjx.sales.service.impl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.sales.sampleengineering.SamplePlanSourceQuery;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SamplePlanSourceQueryTest {
    final ObjectMapper json=new ObjectMapper();
    final SamplePlanSourceQuery query=new SamplePlanSourceQuery(mock(JdbcTemplate.class),json);
    @Test void allThirteenMaterialsSurviveTwoProcessesAndDieIsBoundByRowNotName() throws Exception {
        var doc=json.readTree("""
          {"productId":20,"productCode":"P-20","basis":{"bomId":30,"bomVersion":"B1","routingId":40,"routingVersion":"R1"},
          "spec":{"dieRowRefs":{"RM1||冲孔":{"dieId":8,"dieNo":"DM-8"}}},"bom":{"items":[]},
          "routing":{"items":[{"processId":5,"processName":"冲孔"},{"processId":6,"processName":"手工"}]}}
          """);
        var items=(com.fasterxml.jackson.databind.node.ArrayNode)doc.path("bom").path("items");
        for(int i=0;i<13;i++) { var row=items.addObject(); row.put("materialCode",i==0?"RM1":"RM"+i); row.put("materialName","片"+i); row.put("processName","冲孔"); row.put("processId",5); row.put("baseQty",3); row.put("moduleQty",4); row.put("split","60mm"); row.put("unit","PCS"); }
        var plan=query.fromSnapshot(20,10,1,60,"V1",doc);
        assertTrue(plan.getEligible()); assertEquals(13,plan.getUnlinkedMaterials().size()); assertEquals(2,plan.getRows().size());
        assertEquals("60mm",plan.getUnlinkedMaterials().get(12).get("split")); assertEquals(java.util.List.of(5L),plan.getUnlinkedMaterials().get(0).get("projectIds"));
        assertEquals(8,json.readTree(plan.getRows().get(0).getDieBindingJson()).path("dieId").asInt()); assertNull(plan.getRows().get(1).getDieBindingJson());
        assertEquals("V1",json.readTree(plan.getSourceJson()).path("workSpecVersionNo").asText());
        items.removeAll(); assertEquals(13,plan.getUnlinkedMaterials().size());
    }
    @Test void missingVersionOrMismatchedProductIsHonestlyIneligible() throws Exception {
        var doc=json.readTree("{\"productId\":20,\"bom\":{\"items\":[]},\"routing\":{\"items\":[]}}");
        assertFalse(query.fromSnapshot(20,10,1,60,"V1",doc).getEligible());
        assertFalse(query.fromSnapshot(21,10,1,60,"V1",doc).getEligible());
    }
}
