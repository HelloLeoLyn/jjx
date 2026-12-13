package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.util.List;

public final class InkDemandCommands {
    private InkDemandCommands() {}
    public enum Source { PRODUCTION_ORDER, ENGINEERING_SAMPLE, MANUAL }
    public enum Nature { CONSUME, REPLENISH }
    public enum Status { OPEN, PARTIAL, FULFILLED, COMPLETED, CLOSED }
    public enum ReservationStatus { ACTIVE, USED, RELEASED }
    public enum AllocationStatus { PLANNED, POSTED }
    public record Line(String colorNo,BigDecimal grams) {}
    public record Create(Source sourceType,Long sourceId,String sourceNo,Nature nature,String requestId,String remark,List<Line> lines) {}
    public record Reserve(long batchId,BigDecimal grams,String requestId) {}
    /** 关联真实领用流水，不重复写OUT。备货则按batchId显式关联入库，不猜同色号需求。 */
    public record Allocate(Long batchId,Long ledgerId,BigDecimal grams,String requestId) {}
    public record Close(String reason) {}
}
