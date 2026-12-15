package com.jjx.sales.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 排产前单项检查结果（dev-20261215-004）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanCheckItemVO {
    private String code;
    private String label;
    /** 硬性项：通过=可生成；提示项：通过=无风险提示。 */
    private boolean passed;
    /** 规范版本次要确认时不影响硬性通过，但生成接口仍要求 confirmVersion。 */
    private boolean requiresConfirmation;
    private String message;
}
