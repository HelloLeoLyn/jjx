package com.jjx.engineering.printing.ink;

/** 同事务的领域通知，不经过会吞异常的通知中心。 */
public final class InkDemandEvents {
    private InkDemandEvents() {}
    public record InboundPosted(long batchId,long ledgerId) {}
    public record OrderCancelled(long orderId) {}
}
