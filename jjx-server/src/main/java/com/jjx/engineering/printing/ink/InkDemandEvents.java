package com.jjx.engineering.printing.ink;

/** 同事务的领域通知，不经过会吞异常的通知中心。 */
public final class InkDemandEvents {
    private InkDemandEvents() {}
    public record InboundPosted(long batchId,long ledgerId) {}
    public record OrderCancelled(long orderId) {}
    /** 打样轮次完成/重置或样品单作废：关闭打样需求并释放未使用预占；roundNo为空表示全部轮次。 */
    public record SampleClosed(long sampleOrderId,Integer roundNo,String reason) {}
}
