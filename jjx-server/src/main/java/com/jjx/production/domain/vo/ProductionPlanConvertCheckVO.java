package com.jjx.production.domain.vo;

import com.jjx.sales.domain.vo.PlanCheckItemVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** 计划转工单前检查（dev-20261217-021）：作业规范版本是唯一资料阻断项，其余只提醒。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductionPlanConvertCheckVO {
    private Long planId;
    private String planNo;
    private Long salesOrderId;
    private boolean blocked;
    private java.util.Set<String> unverifiedCodes = java.util.Set.of();
    private boolean resourcesVerified;
    private List<java.util.Map<String,Object>> resourceChecks = List.of();
    private List<String> resourceWarnings = List.of();
    private java.util.Map<String,Object> ink;

    @Builder.Default
    private List<PlanCheckItemVO> blockers = new ArrayList<>();
    @Builder.Default
    private List<PlanCheckItemVO> warnings = new ArrayList<>();
}
