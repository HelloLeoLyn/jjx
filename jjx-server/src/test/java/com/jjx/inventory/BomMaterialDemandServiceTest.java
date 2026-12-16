package com.jjx.inventory;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.*;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.service.impl.BomMaterialDemandService;
import com.jjx.product.mapper.*;
import com.jjx.product.enums.ProductEnums;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BomMaterialDemandServiceTest {
    InventoryMaterialMapper materials;
    EngineeringBomMapper boms;
    EngineeringBomItemMapper items;
    BomMaterialDemandService service;
    static BigDecimal bd(String n) { return new BigDecimal(n); }
    static void eq(String n, BigDecimal value) { assertNotNull(value); assertEquals(0, bd(n).compareTo(value)); }
    @BeforeEach void setup() {
        materials=mock(InventoryMaterialMapper.class);boms=mock(EngineeringBomMapper.class);items=mock(EngineeringBomItemMapper.class);
        service=new BomMaterialDemandService(materials,boms,items);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(),""),EngineeringBomItem.class);
    }
    InventoryMaterial material(long id,String unit) {
        var m=new InventoryMaterial();m.setMaterialId(id);m.setUnit(unit);m.setWidthMm(bd("195"));m.setLengthMm(bd("50000"));
        when(materials.selectById(id)).thenReturn(m);return m;
    }
    EngineeringBomItem ratio(long id,String unit,String base,String module) {
        var r=new EngineeringBomItem();r.setItemId(id);r.setMaterialId(id);r.setMaterialCode("M"+id);r.setUnit(unit);
        r.setBaseQty(bd(base));r.setModuleQty(bd(module));r.setActualIssueQty(bd("0.1667"));return r;
    }
    @Test void sixHundredWithThreePercentLossIs103Not104() {
        material(1,"PCS");var r=ratio(1,"PCS","1","6");r.setLossRate(bd("3"));r.setActualIssueQty(bd("0.1717"));
        var d=service.newDemand(false);d.add(List.of(r),bd("600"));d.requireComplete();eq("103",d.rounded().get(1L));
    }
    @Test void sameMaterialAcrossProductsAndRowsRoundsAfterSumming() {
        material(1,"PCS");var r=ratio(1,"PCS","1","6");var d=service.newDemand(false);
        d.add(List.of(r),bd("3"));d.add(List.of(r),bd("3"));eq("1",d.rounded().get(1L));
    }
    @Test void continuousMetresAndKilogramsKeepFractions() {
        material(1,"M");material(2,"KG");var d=service.newDemand(false);
        d.add(List.of(ratio(1,"M","0.08","1"),ratio(2,"KG","0.01","1")),bd("3"));
        d.requireComplete();eq("0.24",d.rounded().get(1L));eq("0.03",d.rounded().get(2L));
    }
    @Test void pitchUsesOriginalFractionArchiveWidthAndLossOnce() {
        material(1,"㎡");var r=ratio(1,"㎡","1","6");r.setBaseQty(null);r.setModuleQty(null);
        r.setPitchMm(bd("80.55"));r.setPcsPerPitch(3);r.setLossRate(bd("0.5"));r.setActualIssueQty(bd("99"));
        var d=service.newDemand(false);d.add(List.of(r),bd("300"));d.requireComplete();eq("1.5786",d.rounded().get(1L));
    }
    @Test void missingConversionNeverUsesNominalRollGeometry() {
        material(1,"㎡");var d=service.newDemand(false);d.add(List.of(ratio(1,"PCS","1","1")),bd("1"));
        assertEquals(1,d.issues().size());assertTrue(d.rounded().isEmpty());
        assertTrue(assertThrows(BusinessException.class,d::requireComplete).getMessage().contains("UNIT_CONVERSION_MISSING"));
    }
    @Test void savedConversionWithEvidenceIsAppliedBeforeRounding() {
        material(1,"M");var r=ratio(1,"PCS","1","6");r.setUnitFactor(bd("0.48"));r.setUnitFactorBasis("实测定额");
        var d=service.newDemand(false);d.add(List.of(r),bd("3"));d.requireComplete();eq("0.24",d.rounded().get(1L));
    }
    @Test void invalidRawParametersAndMissingQuantityNeverFallBackToSnapshotOrZero() {
        material(1,"PCS");var r=ratio(1,"PCS","1","0");var d=service.newDemand(false);d.add(List.of(r),bd("1"));
        assertThrows(BusinessException.class,d::requireComplete);assertTrue(d.rounded().isEmpty());
        r.setBaseQty(null);r.setModuleQty(null);r.setActualIssueQty(null);r.setQuantity(null);
        var absent=service.newDemand(false);absent.add(List.of(r),bd("1"));assertThrows(BusinessException.class,absent::requireComplete);
    }
    @Test void invalidContributionRemovesPartialTotalForSameMaterial() {
        material(1,"M");var good=ratio(1,"M","1","1");var bad=ratio(1,"PCS","1","1");var d=service.newDemand(false);
        d.add(List.of(good,bad,good),bd("1"));assertTrue(d.rounded().isEmpty());assertFalse(d.issues().isEmpty());
    }
    @Test void minimumIsPreservedAndLegacyAppliedLossNotAppliedTwice() {
        material(1,"M");var r=ratio(1,"M","0.08","1");r.setMinIssueQty(bd("0.5"));var d=service.newDemand(false);
        d.add(List.of(r),bd("3"));eq("0.5",d.rounded().get(1L));
        r.setBaseQty(null);r.setModuleQty(null);r.setActualIssueQty(bd("0.5"));r.setLossRate(bd("10"));
        var legacy=service.newDemand(false);legacy.add(List.of(r),bd("3"));eq("1.5",legacy.rounded().get(1L));
    }
    @Test void absentArchiveNeverReinterpretsHistoricalId() {
        var d=service.newDemand(false);d.add(List.of(ratio(109,"PCS","1","1")),bd("3"));
        assertTrue(assertThrows(BusinessException.class,d::requireComplete).getMessage().contains("物料档案不存在"));
    }
    EngineeringBomItem shared() {
        material(1,"PCS");material(2,"PCS");var r=ratio(1,"PCS","1","6");r.setSourceType("make");r.setSubBomId(10L);
        var sub=new EngineeringBom();sub.setOutputType("MATERIAL");sub.setOutputId(1L);sub.setApproveStatus(ProductEnums.BomStatus.APPROVED.getValue());
        when(boms.selectById(10L)).thenReturn(sub);return r;
    }
    @Test void sharedSubBomExpandsBothPathsBeforeLeafRounding() {
        var parent=shared();when(items.selectList(any())).thenReturn(List.of(ratio(2,"PCS","1","1")));
        var d=service.newDemand(true);d.add(List.of(parent,parent),bd("3"));d.requireComplete();eq("1",d.rounded().get(2L));
    }
    @Test void multipleEligibleBomsWithoutUniqueCurrentStayPending() {
        material(1,"PCS");
        var a=new EngineeringBom();a.setBomId(10L);a.setOutputType("MATERIAL");a.setOutputId(1L);
        a.setApproveStatus(ProductEnums.BomStatus.APPROVED.getValue());a.setIsCurrent(false);
        var b=new EngineeringBom();b.setBomId(11L);b.setOutputType("MATERIAL");b.setOutputId(1L);
        b.setApproveStatus(ProductEnums.BomStatus.APPROVED.getValue());b.setIsCurrent(false);
        when(boms.selectList(any())).thenReturn(List.of(a,b));
        var expansion=service.expandMaterial(1L,BigDecimal.ONE);
        assertEquals(BomMaterialDemandService.ExpansionStatus.PENDING,expansion.status());
        assertTrue(expansion.leaves().isEmpty());
        assertTrue(expansion.message().contains("多个有效制造 BOM"));
    }
    @Test void makeWithoutSubBomIsNotSilentlyTreatedAsBuy() {
        material(1,"PCS");
        var bom=new EngineeringBom();bom.setBomId(10L);bom.setOutputType("MATERIAL");bom.setOutputId(1L);
        bom.setApproveStatus(ProductEnums.BomStatus.APPROVED.getValue());bom.setIsCurrent(true);
        when(boms.selectList(any())).thenReturn(List.of(bom));
        var make=new EngineeringBomItem();make.setItemId(1L);make.setBomId(10L);make.setMaterialId(1L);
        make.setMaterialCode("M1");make.setMaterialName("M1");make.setUnit("PCS");make.setSourceType("make");
        when(items.selectList(any())).thenReturn(List.of(make));
        var expansion=service.expandMaterial(1L,BigDecimal.ONE);
        assertEquals(BomMaterialDemandService.ExpansionStatus.PENDING,expansion.status());
        assertTrue(expansion.leaves().isEmpty());
    }
    @Test void cycleReportsIssueInsteadOfProcurementDemand() {
        var parent=shared();when(items.selectList(any())).thenReturn(List.of(parent));var d=service.newDemand(true);
        d.add(List.of(parent),bd("3"));assertThrows(BusinessException.class,d::requireComplete);assertTrue(d.rounded().isEmpty());
    }

    EngineeringBom bom(long id, long outputId, String code, String version, boolean current) {
        var bom = new EngineeringBom();
        bom.setBomId(id); bom.setBomCode(code); bom.setVersion(version); bom.setBomVersion(version);
        bom.setOutputType("MATERIAL"); bom.setOutputId(outputId); bom.setApproveStatus(ProductEnums.BomStatus.APPROVED.getValue());
        bom.setIsCurrent(current);
        return bom;
    }
    EngineeringBomItem row(long itemId, long bomId, long materialId, String unit, String qty, String sourceType) {
        var row = new EngineeringBomItem();
        row.setItemId(itemId); row.setBomId(bomId); row.setMaterialId(materialId);
        row.setMaterialCode("RM" + materialId); row.setMaterialName("材料" + materialId);
        row.setUnit(unit); row.setQuantity(bd(qty)); row.setSourceType(sourceType);
        return row;
    }
    @Test void expansionReturnsWholeGroupWithChainsAcrossThreeLevelsAndMultipleLeaves() {
        var m1 = material(1, "PCS"); m1.setMaterialCode("RM1");
        var m2 = material(2, "PCS"); m2.setMaterialCode("RM2");
        var m3 = material(3, "㎡"); m3.setMaterialCode("RM3");
        var m4 = material(4, "PCS"); m4.setMaterialCode("RM4");
        var m5 = material(5, "PCS"); m5.setMaterialCode("RM5");
        var top = bom(10, 1, "RM1-MFG", "V1", true);
        var mid = bom(20, 2, "RM2-MFG", "V2", true);
        when(boms.selectById(10L)).thenReturn(top);
        when(boms.selectById(20L)).thenReturn(mid);
        when(boms.selectList(any())).thenReturn(List.of(top));
        var make = row(1, 10, 2, "PCS", "2", "make"); make.setSubBomId(20L);
        var topBuy = row(2, 10, 5, "PCS", "3", "buy");
        var leafA = row(3, 20, 3, "㎡", "0.5", "buy");
        var leafB = row(4, 20, 4, "PCS", "4", "buy");
        when(items.selectList(any())).thenReturn(List.of(make, topBuy), List.of(leafA, leafB));
        var expansion = service.expandMaterial(1L, bd("1"));
        assertEquals(BomMaterialDemandService.ExpansionStatus.OK, expansion.status());
        assertEquals(3, expansion.leaves().size());
        var three = expansion.leaves().stream().filter(l -> l.materialId() == 3L).findFirst().orElseThrow();
        eq("1", three.quantity());
        eq("1", three.unitQuantity());
        assertTrue(three.conversionText().contains("1 PCS = 1 ㎡"));
        assertEquals(2, three.bomChain().size());
        assertTrue(three.bomChainTexts().get(0).contains("RM1-MFG V1"));
        assertTrue(three.bomChainTexts().get(0).contains("RM2-MFG V2"));
        var four = expansion.leaves().stream().filter(l -> l.materialId() == 4L).findFirst().orElseThrow();
        eq("8", four.quantity());
        var five = expansion.leaves().stream().filter(l -> l.materialId() == 5L).findFirst().orElseThrow();
        eq("3", five.quantity());
        assertEquals(1, five.bomChain().size());
    }
    @Test void intermediateAmbiguousBomMakesWholeGroupPending() {
        material(1, "PCS"); material(2, "PCS");
        var top = bom(10, 1, "RM1-MFG", "V1", true);
        var a = bom(20, 2, "RM2-MFG-A", "V1", false);
        var b = bom(21, 2, "RM2-MFG-B", "V1", false);
        when(boms.selectById(20L)).thenReturn(a);
        when(boms.selectList(any())).thenReturn(List.of(top), List.of(a, b));
        var make = row(1, 10, 2, "PCS", "1", "make"); make.setSubBomId(20L);
        when(items.selectList(any())).thenReturn(List.of(make));
        var expansion = service.expandMaterial(1L, bd("1"));
        assertEquals(BomMaterialDemandService.ExpansionStatus.PENDING, expansion.status());
        assertTrue(expansion.leaves().isEmpty());
        assertTrue(expansion.message().contains("多个有效版本"));
    }
    @Test void intermediateMissingBomMakesWholeGroupPending() {
        material(1, "PCS"); material(2, "PCS");
        var top = bom(10, 1, "RM1-MFG", "V1", true);
        when(boms.selectList(any())).thenReturn(List.of(top));
        var make = row(1, 10, 2, "PCS", "1", "make");
        when(items.selectList(any())).thenReturn(List.of(make));
        var expansion = service.expandMaterial(1L, bd("1"));
        assertEquals(BomMaterialDemandService.ExpansionStatus.PENDING, expansion.status());
        assertTrue(expansion.leaves().isEmpty());
        assertTrue(expansion.message().contains("缺 BOM"));
    }
    @Test void cycleMakesWholeGroupPending() {
        material(1, "PCS"); material(2, "PCS");
        var top = bom(10, 1, "RM1-MFG", "V1", true);
        var mid = bom(20, 2, "RM2-MFG", "V1", true);
        when(boms.selectById(10L)).thenReturn(top);
        when(boms.selectById(20L)).thenReturn(mid);
        when(boms.selectList(any())).thenReturn(List.of(top), List.of(mid), List.of(top));
        var toMid = row(1, 10, 2, "PCS", "1", "make"); toMid.setSubBomId(20L);
        var back = row(2, 20, 1, "PCS", "1", "make"); back.setSubBomId(10L);
        when(items.selectList(any())).thenReturn(List.of(toMid), List.of(back));
        var expansion = service.expandMaterial(1L, bd("1"));
        assertEquals(BomMaterialDemandService.ExpansionStatus.PENDING, expansion.status());
        assertTrue(expansion.leaves().isEmpty());
        assertTrue(expansion.message().contains("循环"));
    }
}
