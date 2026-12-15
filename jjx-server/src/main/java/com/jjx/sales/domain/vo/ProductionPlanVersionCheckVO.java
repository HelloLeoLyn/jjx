package com.jjx.sales.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/** 生成生产计划前的规范版本检查（dev-20261215-002）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductionPlanVersionCheckVO {
    /** 存在可二次确认继续的版本问题（更新未发布版本 / 客户回签版本不一致）。 */
    private boolean requiresConfirmation;
    /** 存在必须先处理的阻断项（例如无已发布版本）。 */
    private boolean blocked;
    @Builder.Default
    private List<Issue> issues = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Issue {
        /** NO_PUBLISHED / UNPUBLISHED_NEWER / CONFIRMED_VERSION_MISMATCH */
        private String kind;
        private Long itemId;
        private Long productId;
        private String productCode;
        private String productName;
        private Long latestVersionId;
        private String latestVersionNo;
        private Long confirmedVersionId;
        private String confirmedVersionNo;
        private Long unpublishedVersionId;
        private String unpublishedVersionNo;
        private String unpublishedStatus;
        private String message;
    }
}
