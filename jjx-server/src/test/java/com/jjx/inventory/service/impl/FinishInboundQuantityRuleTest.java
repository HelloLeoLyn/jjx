package com.jjx.inventory.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** 成品可入量扣减（dev-20261213-029）：成品 + 半成品不重复。 */
class FinishInboundQuantityRuleTest {

    private void eq(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }

    @Test
    void subtractsSemiInbound() {
        eq("870", FinishInboundQuantityRule.netOf(new BigDecimal("1000"), new BigDecimal("130")));
    }

    @Test
    void keepsRawWhenNoSemiInbound() {
        eq("1000", FinishInboundQuantityRule.netOf(new BigDecimal("1000"), BigDecimal.ZERO));
        eq("1000", FinishInboundQuantityRule.netOf(new BigDecimal("1000"), null));
    }

    @Test
    void clampsToZeroWhenSemiExceedsFinished() {
        eq("0", FinishInboundQuantityRule.netOf(new BigDecimal("100"), new BigDecimal("130")));
    }

    @Test
    void nullRawIsZero() {
        eq("0", FinishInboundQuantityRule.netOf(null, new BigDecimal("10")));
    }
}
