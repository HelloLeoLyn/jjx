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
    /** 未核验检查项编码（如 PRINT_RESOURCE/ORDER_KIT）。 */
    @Builder.Default
    private java.util.Set<String> unverifiedCodes = java.util.Set.of();
    /** 工程资源预检是否已核验（网版/菲林需求）。 */
    private boolean resourcesVerified;
    /** 工程资源核对明细（网版/菲林），只读；没有数据时为空。 */
    @Builder.Default
    private List<java.util.Map<String, Object>> resourceChecks = List.of();
    /** 刀模等关联档案提示（只提醒）。 */
    @Builder.Default
    private List<String> resourceWarnings = List.of();
    /** 油墨准备（色号/可用量）；未核验或无数据由前端按需展示。 */
    private java.util.Map<String, Object> ink;
    /** 规范版本问题明细（兼容既有回签版本/更新未发布版本判定）。 */
    @Builder.Default
    private List<ProductionPlanVersionCheckVO.Issue> issues = new ArrayList<>();
    private Map<String, Object> kitPreview;
    private Map<String, Object> stockPreview;
    private Map<String, Object> materialPreview;
    private Map<String, Object> semiPreview;
}
