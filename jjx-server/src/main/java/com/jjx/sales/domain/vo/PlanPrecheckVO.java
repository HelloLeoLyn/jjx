package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** 生产计划统一入口的完整排产前检查（硬性项 + 提示项，dev-20261215-004）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanPrecheckVO {
    private Long orderId;
    private String orderNo;
    private String customerName;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private Date deliveryDate;
    private Integer totalQuantity;
    /** 存在任一未通过的硬性项。 */
    private boolean blocked;
    /** 规范版本存在需二次确认项（不阻断生成，但生成需 confirmVersion=true）。 */
    private boolean requiresConfirmation;
    @Builder.Default
    private List<PlanCheckItemVO> hardChecks = new ArrayList<>();
    @Builder.Default
    private List<PlanCheckItemVO> warnings = new ArrayList<>();
    /** 兼容原有规范版本问题明细。 */
    @Builder.Default
    private List<ProductionPlanVersionCheckVO.Issue> issues = new ArrayList<>();
    private Map<String, Object> kitPreview;
    private Map<String, Object> stockPreview;
    private Map<String, Object> materialPreview;
    /** 015：半成品可用性明细（需求、库存可用、在制/采购供给、库存抵扣、缺口与需生产/需采购）。 */
    private Map<String, Object> semiPreview;
}
