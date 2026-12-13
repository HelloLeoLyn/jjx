package com.jjx.inventory.service.impl;

import java.math.BigDecimal;

/**
 * 完工入库成品可入量（dev-20261213-029）。
 *
 * <p>同一批产出只能落一处：已按半成品入过库的数量，必须从成品可入量里扣掉，
 * 否则成品与半成品会各算一次。扣到 0 就是没有可入成品。</p>
 */
public final class FinishInboundQuantityRule {

    private FinishInboundQuantityRule() {
    }

    public static BigDecimal netOf(BigDecimal rawFinishedQuantity, BigDecimal semiInboundQuantity) {
        BigDecimal base = rawFinishedQuantity == null ? BigDecimal.ZERO : rawFinishedQuantity;
        BigDecimal semi = semiInboundQuantity == null ? BigDecimal.ZERO : semiInboundQuantity;
        if (semi.signum() <= 0) {
            return base;
        }
        BigDecimal net = base.subtract(semi);
        return net.signum() > 0 ? net : BigDecimal.ZERO;
    }
}
