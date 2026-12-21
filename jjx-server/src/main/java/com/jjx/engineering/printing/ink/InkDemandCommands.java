package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.util.List;

public final class InkDemandCommands {
    private InkDemandCommands() {}
    public enum Source { PRODUCTION_ORDER, ENGINEERING_SAMPLE, MANUAL }
    public enum Nature { CONSUME, REPLENISH }
    public enum Status { OPEN, PARTIAL, FULFILLED, COMPLETED, CLOSED }
    public enum ReservationStatus { ACTIVE, USED, RELEASED }
    /** PLANNED=已调配待领用；POSTED=已领用回填；RELEASED=调配单撤销/报废后释放的未领用计划。 */
    public enum AllocationStatus { PLANNED, POSTED, RELEASED }
    /** 需求行有效覆盖状态：NONE=未处理；PLANNED/RESERVED/POSTED=仅该来源部分覆盖；PARTIAL=多来源部分覆盖；COVERED=有效覆盖满足需求。 */
    public enum CoverageStatus { NONE, PLANNED, RESERVED, POSTED, PARTIAL, COVERED }
    public record Line(String colorNo,BigDecimal grams) {}
    public record Create(Source sourceType,Long sourceId,String sourceNo,Nature nature,String requestId,String remark,List<Line> lines,Integer sourceRoundNo,Long sourceProcessId) {
        /** 旧调用方/旧生产请求兼容：不携带打样轮次与工序。 */
        public Create(Source sourceType,Long sourceId,String sourceNo,Nature nature,String requestId,String remark,List<Line> lines) {
            this(sourceType,sourceId,sourceNo,nature,requestId,remark,lines,null,null);
        }
    }
    public record Reserve(long batchId,BigDecimal grams,String requestId) {}
    /** 关联真实领用流水，不重复写OUT。备货则按batchId显式关联入库，不猜同色号需求。 */
    public record Allocate(Long batchId,Long ledgerId,BigDecimal grams,String requestId) {}
    public record Close(String reason) {}
    /** 009：勾选多条同色号消耗需求行做合并调墨预检；只读，不落库。 */
    public record MixPlan(List<Long> lineIds) {}
    /** 009：合并调墨的幂等键；同一 requestId 重放不再生成第二张调配单。 */
    public record Mix(String requestId,List<Long> lineIds) {}
    /** 009：合并调墨=一张调配单（唯一入库凭据）+ 参与需求行的 PLANNED 分配，同一事务。 */
    public record MixCreate(InkBatchCommands.Save batch,Mix mix) {}
}
