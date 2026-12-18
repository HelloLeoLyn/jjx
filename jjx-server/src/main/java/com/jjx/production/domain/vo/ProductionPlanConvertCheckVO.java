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
    @Builder.Default
    private List<PlanCheckItemVO> blockers = new ArrayList<>();
    @Builder.Default
    private List<PlanCheckItemVO> warnings = new ArrayList<>();
}
