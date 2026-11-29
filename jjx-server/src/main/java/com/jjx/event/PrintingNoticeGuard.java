package com.jjx.event;
import java.util.Map;
/** 投递前按业务真源校验聚合提醒仍有效；不得在这里变更业务状态。 */
public interface PrintingNoticeGuard {
    boolean supports(String eventCode);
    boolean refresh(Map<String,Object> payload);
}
