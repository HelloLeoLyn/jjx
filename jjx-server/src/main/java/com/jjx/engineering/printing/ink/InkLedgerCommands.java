package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;

public final class InkLedgerCommands {
    private InkLedgerCommands() {}

    /** 盘点：把罐结存调整到实际盘点数（可正可负，必须带原因）；expectedRevision 防并发覆盖。 */
    public record Adjust(Long batchId, BigDecimal targetGrams, Integer expectedRevision, String reason) {}

    /** 红冲：引用原流水反向记账，必须带原因。 */
    public record Reverse(String reason) {}
}
