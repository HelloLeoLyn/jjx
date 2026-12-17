package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 同步监听；异常向原事务传播，入库/取消与需求变化一起提交或回滚。 */
@Component @RequiredArgsConstructor
public class InkDemandLifecycle {
    private final InkDemandService service;
    @EventListener public void inbound(InkDemandEvents.InboundPosted event){service.inboundPosted(event);}
    @EventListener public void cancel(InkDemandEvents.OrderCancelled event){service.cancelOrder(event.orderId());}
    @EventListener public void sampleClosed(InkDemandEvents.SampleClosed event){service.closeSample(event.sampleOrderId(),event.roundNo(),event.reason());}
}
