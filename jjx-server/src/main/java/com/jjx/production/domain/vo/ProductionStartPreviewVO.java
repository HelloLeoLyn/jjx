package com.jjx.production.domain.vo;

import com.jjx.production.domain.entity.ProductionOrder;
import java.util.List;

/** 单工单只读开工预检，和正式开工复用硬条件；资源只提醒。 */
public record ProductionStartPreviewVO(ProductionOrder order, String workSpecVersionNo, List<Check> conditions, List<String> warnings) {
    public record Check(String code, String label, boolean passed, String message) {}
    public boolean isBlocked() { return conditions.stream().anyMatch(check -> !check.passed()); }
}
