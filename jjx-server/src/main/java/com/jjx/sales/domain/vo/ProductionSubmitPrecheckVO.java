package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** 提交生产前检查（dev-20261217-021）：客户回签是入口前提，资源/规范资料只提醒。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductionSubmitPrecheckVO {
    private Long orderId;
    private String orderNo;
    private String customerName;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private Date deliveryDate;
    private Integer totalQuantity;
    /** 存在阻断项（仅客户回签入口前提或订单状态不允许提交）。 */
    private boolean blocked;
    /** 规范版本存在需二次确认事项（新版未发布/回签版本不一致），提交需 confirmVersion=true。 */
    private boolean requiresConfirmation;
    private boolean submitted;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime submittedTime;
    private String submittedBy;
    @Builder.Default
    private List<PlanCheckItemVO> blockers = new ArrayList<>();
    @Builder.Default
    private List<PlanCheckItemVO> warnings = new ArrayList<>();
    /** 规范版本问题明细（兼容既有回签版本/更新未发布版本判定）。 */
    @Builder.Default
    private List<ProductionPlanVersionCheckVO.Issue> issues = new ArrayList<>();
    private Map<String, Object> kitPreview;
    private Map<String, Object> stockPreview;
    private Map<String, Object> materialPreview;
    private Map<String, Object> semiPreview;
}
