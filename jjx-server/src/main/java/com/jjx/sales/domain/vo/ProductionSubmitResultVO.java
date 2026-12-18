package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 提交生产结果（dev-20261217-021）：只做销售交接并自动生成计划，不预占、不固定最终生产数量。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductionSubmitResultVO {
    private Long orderId;
    private String orderNo;
    private int planCount;
    @Builder.Default
    private List<Long> planIds = new ArrayList<>();
    /** 重复提交命中已有活动计划时幂等返回。 */
    private boolean alreadySubmitted;
    private String submittedBy;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime submittedTime;
    @Builder.Default
    private List<PlanCheckItemVO> warnings = new ArrayList<>();
    @Builder.Default
    private List<ProductionPlanVersionCheckVO.Issue> issues = new ArrayList<>();
}
