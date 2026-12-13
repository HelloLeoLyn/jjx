package com.jjx.inventory.master;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 半成品编码/名称规则（dev-20261213-021）：同一项目集合永远得到同一编码。 */
class SemiFinishedCodeRuleTest {

    @Test
    void buildsCodeFromModelAndProcessCodes() {
        assertEquals("SFG-GF-187-101-103",
                SemiFinishedCodeRule.code("GF-187", List.of("SP-101", "SP-103")));
    }

    @Test
    void singleProjectIsItsOwnCode() {
        assertEquals("SFG-GF-187-101", SemiFinishedCodeRule.code("GF-187", List.of("SP-101")));
    }

    @Test
    void differentProjectSetGivesDifferentCode() {
        String a = SemiFinishedCodeRule.code("GF-187", List.of("SP-101", "SP-103"));
        String b = SemiFinishedCodeRule.code("GF-187", List.of("SP-101", "SP-406"));
        org.junit.jupiter.api.Assertions.assertNotEquals(a, b);
    }

    @Test
    void buildsNameByJoiningProcessNames() {
        assertEquals("GF-187 面板+面板隔片+防水圈",
                SemiFinishedCodeRule.name("GF-187", List.of("面板", "面板隔片", "防水圈")));
    }

    @Test
    void emptyProjectsRejected() {
        assertThrows(IllegalArgumentException.class, () -> SemiFinishedCodeRule.code("GF-187", List.of()));
        assertThrows(IllegalArgumentException.class, () -> SemiFinishedCodeRule.name("GF-187", List.of()));
    }

    @Test
    void blankModelRejected() {
        assertThrows(IllegalArgumentException.class, () -> SemiFinishedCodeRule.code("  ", List.of("SP-101")));
    }
}
