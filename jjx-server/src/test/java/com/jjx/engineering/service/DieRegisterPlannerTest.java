package com.jjx.engineering.service;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class DieRegisterPlannerTest {
    DieRegisterPlanner planner=new DieRegisterPlanner();
    DieRegisterPlanner.Row row(int line,String model,String detail) {return new DieRegisterPlanner.Row(line,model,detail,2,java.time.LocalDate.of(2026,12,4),"A1","原备注",null);}
    @Test void workbookPreservesRawNonblankTextAndNumericZeroRemark() throws Exception {
        byte[] bytes;
        try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var output=new java.io.ByteArrayOutputStream()) {
            var sheet=book.createSheet();var header=sheet.createRow(0);String[] names={"客户","刀模祥情","数量","入库日期","A-Fc","备注","刀模明细"};
            for(int i=0;i<names.length;i++)header.createCell(i).setCellValue(names[i]);
            var row=sheet.createRow(1);row.createCell(0).setCellValue("AD-001");row.createCell(1).setCellValue("报废 ");row.createCell(4).setCellValue(" A1 ");row.createCell(5).setCellValue(0);
            book.write(output);bytes=output.toByteArray();
        }
        var group=planner.read(new java.io.ByteArrayInputStream(bytes)).groups().get(0);
        assertEquals("报废 ",group.detail());assertEquals(" A1 ",group.main().location());assertEquals("0",group.main().remark());
    }
    @Test void sharedRowsOnlyContributeModelsAndMainProvidesFields() {
        var plan=planner.plan(List.of(row(2,"AD-005","刀模共用AD-010"),row(3,"AD-010","报废外形刀")));
        assertEquals(1,plan.groups().size());assertEquals(2,plan.relations());assertEquals("报废外形刀",plan.groups().get(0).detail());assertEquals("AD-010",plan.groups().get(0).main().model());
    }
    @Test void slashTargetsAndParentheticalNotesAreParsedWithoutGuessing() {
        assertEquals(List.of("SF-001","SF-009"),planner.targets("刀模共用sf-001/009（已报废）"));
        assertEquals(List.of("GF-94"),planner.targets("刀模共用GF-94"));
        assertEquals(List.of("AD-010"),planner.targets("打样（外形共用AD-010，其它切割）"));
    }
    @Test void missingTargetCreatesOnePlaceholderGroupAndWarning() {
        var plan=planner.plan(List.of(row(2,"AD-005","共用AD-010")));
        assertEquals(1,plan.groups().size());assertEquals(2,plan.relations());assertTrue(plan.groups().get(0).placeholder());assertNull(plan.groups().get(0).main().quantity());assertFalse(plan.warnings().isEmpty());
    }
    @Test void duplicatesLastWinsAndBlankRowsAreVisible() {
        var plan=planner.plan(List.of(row(2,"GF-702","旧"),row(3,"GF-702","新"),row(4,"",null)));
        assertEquals("新",plan.groups().get(0).detail());assertEquals(1,plan.warnings().size());assertEquals(1,plan.skipped().size());
    }
    @Test void cyclesRejectWholeComponentWithEverySourceLine() {
        var plan=planner.plan(List.of(row(2,"A-001","共用B-001"),row(3,"B-001","共用A-001"),row(4,"C-001","共用A-001"),row(5,"D-001","独立")));
        assertEquals(1,plan.groups().size());assertEquals(3,plan.errors().size());assertEquals("D-001",plan.groups().get(0).main().model());
    }
    @Test void multiplePhysicalMainRowsRejectGroupWithoutGuessing() {
        var plan=planner.plan(List.of(row(2,"A-001","外形共用B-001，背胶共用C-001"),row(3,"B-001","外形刀"),row(4,"C-001","背胶刀")));
        assertTrue(plan.groups().isEmpty());assertEquals(3,plan.errors().size());
    }
    @Test void malformedTargetIsVisibleAndDoesNotPreventIndependentGroups() {
        var plan=planner.plan(List.of(row(2,"A-001","共用???"),row(3,"D-001","独立")));
        assertEquals(1,plan.groups().size());assertEquals(2,plan.errors().get(0).line());
    }
    @Test void breakdownIsAppendedAndLongTextNotSilentlyTruncated() {
        var r=new DieRegisterPlanner.Row(2,"AD-001","原文",null,null,null,null,"内孔刀");
        assertEquals("原文；明细：内孔刀",planner.plan(List.of(r)).groups().get(0).detail());
        assertTrue(planner.plan(List.of(row(2,"AD-001","长".repeat(501)))).groups().isEmpty());
    }
}
