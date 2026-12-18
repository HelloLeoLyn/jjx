package com.jjx.production.service.impl;

import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.domain.vo.SemiCoverageRowVO;
import com.jjx.production.domain.vo.SemiProjectCoverageVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 半成品按「机种 + 项目集合」识别与抵扣（dev-20261217-015 返工），隔离 H2。
 *
 * <p>严格子集（不带 BOM 不需要的项目）；按项目材料逐项抵扣，不要求凑齐整套；
 * 整组→组合→单项目、同一库存不重复抵扣、各项目按自己的剩余量继续展开下层原料。</p>
 */
class SemiFinishedProjectCoverageTest extends AbstractManufacturingRequirementTest {

    @BeforeEach
    void seedSemi() {
        db.update("INSERT INTO inventory_material_category(category_id,category_code,category_name,category_path) " +
                "VALUES (14,'SEMI','半成品','SEMI')");
        db.update("INSERT INTO engineering_standard_process(process_id,process_code,process_name) VALUES " +
                "(17,'SP-101','面板'),(19,'SP-103','面板隔片'),(20,'SP-104','面板背胶')");
        semi(2014L, "SFG-P1-101", "GF面板");
        semi(2015L, "SFG-P1-103", "GF面板隔片");
        semi(2016L, "SFG-P1-104", "GF面板背胶");
        semi(2017L, "SFG-P1-101-103-104", "GF组合");
        semi(2018L, "SFG-P1-103-104", "GF组合2");
    }

    private void semi(long materialId, String code, String name) {
        db.update("INSERT INTO inventory_material(material_id,material_code,material_name,unit,status,product_id,category_id) " +
                "VALUES (?,?,?,'PCS',1,1,14)", materialId, code, name);
        db.update("INSERT INTO inventory_stock VALUES (?,100,0)", materialId);
    }

    private void rootLine(long itemId, long materialId, long processId, String base) {
        db.update("INSERT INTO engineering_bom_item(item_id,bom_id,parent_material_id,material_id,material_code," +
                        "material_name,unit,module_qty,base_qty,loss_rate,source_type,item_order,review_status,process_id) " +
                        "VALUES (?,10,NULL,?,?,?,'PCS',1,?,0,'buy',?,3,?)",
                itemId, materialId, "M" + materialId, "物料" + materialId,
                new BigDecimal(base), (int) itemId, processId);
    }

    private void eq(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @Test
    void bomV11OnlyUsesSubsetProjects() {
        // BOM 需要 面板(17) + 面板背胶(20)：只能使用 101、104，103/组合（含隔片）不能用
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        RequirementSummaryVO summary = preview(250L, null);

        eq("100", summary.getSemiCoveredQuantity());
        List<SemiCoverageRowVO> rows = summary.getSemiCoverage();
        assertEquals(2, rows.size());
        assertEquals(List.of("SFG-P1-101", "SFG-P1-104"),
                rows.stream().map(SemiCoverageRowVO::getMaterialCode).toList());
        assertEquals(List.of("SINGLE", "SINGLE"),
                rows.stream().map(SemiCoverageRowVO::getKind).toList());
        eq("100", rows.get(0).getAllocatedQty());
        eq("100", rows.get(1).getAllocatedQty());
        // 两个单项目必须组合成100套，剩余150展开原料；不能按200台抵扣
        assertEquals("150/1", line(summary, 100L).getLossAppliedQtyExact());
        assertEquals("150/1", line(summary, 200L).getLossAppliedQtyExact());
    }

    @Test
    void bomV12UsesAllSubsetsInFullComboSingleOrder() {
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        rootLine(103L, 300L, 19L, "1");
        RequirementSummaryVO summary = preview(250L, null);

        eq("200", summary.getSemiCoveredQuantity());
        List<SemiCoverageRowVO> rows = summary.getSemiCoverage();
        assertEquals(List.of("SFG-P1-101-103-104", "SFG-P1-103-104", "SFG-P1-101", "SFG-P1-103", "SFG-P1-104"),
                rows.stream().map(SemiCoverageRowVO::getMaterialCode).toList());
        assertEquals(List.of("FULL", "COMBO", "SINGLE", "SINGLE", "SINGLE"),
                rows.stream().map(SemiCoverageRowVO::getKind).toList());
        eq("100", rows.get(0).getAllocatedQty());
        eq("100", rows.get(1).getAllocatedQty());
        eq("100", rows.get(2).getAllocatedQty());
        eq("50", rows.get(3).getAllocatedQty());
        eq("50", rows.get(4).getAllocatedQty());
        // 按项目材料抵扣：项目17剩50，项目20、19被单项目半成品抵完
        Map<Long, SemiProjectCoverageVO> projects = summary.getSemiProjectCoverage().stream()
                .collect(Collectors.toMap(SemiProjectCoverageVO::getProjectId, project -> project));
        eq("200", projects.get(17L).getSemiCoveredQty());
        eq("250", projects.get(20L).getSemiCoveredQty());
        eq("250", projects.get(19L).getSemiCoveredQty());
        eq("50", line(summary, 100L).getLossAppliedQtyApprox());
        eq("0", line(summary, 200L).getLossAppliedQtyApprox());
        eq("0", line(summary, 300L).getLossAppliedQtyApprox());
    }

    @Test
    void currentFourProjectStockDeductsMaterialsByProject() {
        db.update("DELETE FROM inventory_stock WHERE material_id BETWEEN 2014 AND 2018");
        db.update("DELETE FROM inventory_material WHERE material_id BETWEEN 2014 AND 2018");
        db.update("INSERT INTO engineering_standard_process(process_id,process_code,process_name) VALUES " +
                "(76,'SP-112','撕贴正面保护膜'),(77,'SP-113','撕贴反面保护膜')");
        material(400L, "RM400", "反膜原料", "PCS");
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        rootLine(103L, 300L, 76L, "1");
        rootLine(104L, 400L, 77L, "1");
        semiWithStock(2030L, "SFG-P1-101", "面板", "60");
        semiWithStock(2031L, "SFG-P1-104", "背胶", "50");
        semiWithStock(2032L, "SFG-P1-112", "正膜", "35");
        semiWithStock(2033L, "SFG-P1-113", "反膜", "25");
        semiWithStock(2034L, "SFG-P1-101-104", "面板+背胶", "50");
        semiWithStock(2035L, "SFG-P1-112-113", "正膜+反膜", "40");
        semiWithStock(2036L, "SFG-P1-101-113", "面板+反膜", "15");
        semiWithStock(2037L, "SFG-P1-101-104-112", "面板+背胶+正膜", "20");
        semiWithStock(2038L, "SFG-P1-104-112-113", "背胶+正膜+反膜", "15");
        semiWithStock(2039L, "SFG-P1-101-104-112-113", "四项目整组", "30");

        RequirementSummaryVO summary = preview(580L, null);

        eq("125", summary.getSemiCoveredQuantity());
        Map<String, BigDecimal> allocated = summary.getSemiCoverage().stream()
                .collect(Collectors.toMap(SemiCoverageRowVO::getMaterialCode,
                        row -> row.getAllocatedQty() == null ? BigDecimal.ZERO : row.getAllocatedQty()));
        eq("30", allocated.get("SFG-P1-101-104-112-113"));
        eq("20", allocated.get("SFG-P1-101-104-112"));
        eq("15", allocated.get("SFG-P1-104-112-113"));
        eq("50", allocated.get("SFG-P1-101-104"));
        eq("15", allocated.get("SFG-P1-101-113"));
        eq("40", allocated.get("SFG-P1-112-113"));
        eq("60", allocated.get("SFG-P1-101"));
        eq("50", allocated.get("SFG-P1-104"));
        eq("35", allocated.get("SFG-P1-112"));
        eq("25", allocated.get("SFG-P1-113"));
        Map<Long, SemiProjectCoverageVO> projects = summary.getSemiProjectCoverage().stream()
                .collect(Collectors.toMap(SemiProjectCoverageVO::getProjectId, project -> project));
        eq("175", projects.get(17L).getSemiCoveredQty());
        eq("165", projects.get(20L).getSemiCoveredQty());
        eq("140", projects.get(76L).getSemiCoveredQty());
        eq("125", projects.get(77L).getSemiCoveredQty());
        eq("405", line(summary, 100L).getLossAppliedQtyApprox());
        eq("415", line(summary, 200L).getLossAppliedQtyApprox());
        eq("440", line(summary, 300L).getLossAppliedQtyApprox());
        eq("455", line(summary, 400L).getLossAppliedQtyApprox());
    }

    private void semiWithStock(long materialId, String code, String name, String stock) {
        semi(materialId, code, name);
        db.update("UPDATE inventory_stock SET total_quantity=? WHERE material_id=?",
                new BigDecimal(stock), materialId);
    }

    @Test
    void oneSemiUnitCoversOneProductUnitNotBomQuantity() {
        db.update("DELETE FROM inventory_stock WHERE material_id <> 2014");
        rootLine(101L, 100L, 17L, "2");
        RequirementSummaryVO summary = preview(3L, null);

        eq("3", summary.getSemiCoveredQuantity());
        eq("3", summary.getSemiCoverage().get(0).getAllocatedQty());
        org.junit.jupiter.api.Assertions.assertTrue(summary.getLines().stream()
                .allMatch(l -> l.getLossAppliedQtyApprox() == null || l.getLossAppliedQtyApprox().signum() == 0));
    }

    @Test
    void manualSemiSelectionLimitsOnlyChosenSubsetsAndRemainingMaterials() {
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        rootLine(103L, 300L, 19L, "1");
        RequirementPreviewRequest request = new RequirementPreviewRequest();
        request.setProductId(1L);
        request.setQuantity(new BigDecimal("250"));
        request.setDemandDate(DEMAND_DATE);
        request.setSemiConsume(Map.of(2017L, new BigDecimal("10"), 2014L, new BigDecimal("20")));
        RequirementSummaryVO summary = service.preview(request);

        eq("10", summary.getSemiCoveredQuantity());
        assertEquals(0, new BigDecimal("10").compareTo(summary.getSemiCoverage().stream()
                .filter(row -> "SFG-P1-101-103-104".equals(row.getMaterialCode()))
                .findFirst().orElseThrow().getAllocatedQty()));
        eq("20", summary.getSemiCoverage().stream()
                .filter(row -> "SFG-P1-101".equals(row.getMaterialCode()))
                .findFirst().orElseThrow().getAllocatedQty());
        assertEquals("220/1", line(summary, 100L).getLossAppliedQtyExact());
    }

    @Test
    void manualFinishedConsumptionChangesRemainingProductionQuantity() {
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        rootLine(103L, 300L, 19L, "1");
        db.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,unit,status,safe_stock) "
                + "VALUES(1001,'PRODUCT',1,'PCS',1,0)");
        db.update("INSERT INTO inventory_stock_item(item_id,inventory_item_id,material_id,warehouse_id,"
                + "location_id,batch_no,quantity,reserved_quantity,status) "
                + "VALUES(1001,1001,NULL,1,1,'FG',100,0,1)");
        RequirementPreviewRequest request = new RequirementPreviewRequest();
        request.setProductId(1L);
        request.setQuantity(new BigDecimal("250"));
        request.setDemandDate(DEMAND_DATE);
        request.setFinishedConsume(new BigDecimal("30"));
        RequirementSummaryVO summary = service.preview(request);

        eq("30", summary.getProductRequirement().getAllocatedStock());
        eq("220", summary.getProductRequirement().getProductionQtyApprox());
        eq("200", summary.getSemiCoveredQuantity());
    }

    @Test
    void oneProjectWithoutSemiStockStillDeductsOtherProjects() {
        db.update("UPDATE inventory_stock SET total_quantity=0 WHERE material_id IN (2016,2017,2018)");
        rootLine(101L, 100L, 17L, "1");
        rootLine(102L, 200L, 20L, "1");
        RequirementSummaryVO summary = preview(250L, null);

        Map<Long, SemiProjectCoverageVO> projects = summary.getSemiProjectCoverage().stream()
                .collect(Collectors.toMap(SemiProjectCoverageVO::getProjectId, project -> project));
        eq("100", projects.get(17L).getSemiCoveredQty());
        eq("0", projects.get(20L).getSemiCoveredQty());
        eq("0", summary.getSemiCoveredQuantity());
        eq("100", summary.getSemiCoverage().stream()
                .filter(row -> "SFG-P1-101".equals(row.getMaterialCode()))
                .findFirst().orElseThrow().getAllocatedQty());
        eq("150", line(summary, 100L).getLossAppliedQtyApprox());
        eq("250", line(summary, 200L).getLossAppliedQtyApprox());
    }

    @Test
    void semiShortageIsReportedButNotBlocking() {
        db.update("DELETE FROM inventory_stock WHERE material_id <> 2014");
        db.update("UPDATE inventory_stock SET total_quantity=10 WHERE material_id=2014");
        rootLine(101L, 100L, 17L, "1");
        RequirementSummaryVO summary = preview(100L, null);

        eq("10", summary.getSemiCoveredQuantity());
        assertEquals(1, summary.getSemiCoverage().size());
        eq("90", summary.getSemiCoverage().get(0).getGapQty());
        assertEquals("90/1", line(summary, 100L).getLossAppliedQtyExact());
    }
}
