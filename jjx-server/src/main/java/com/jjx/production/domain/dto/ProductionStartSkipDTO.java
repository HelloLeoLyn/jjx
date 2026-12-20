package com.jjx.production.domain.dto;

/** 开工跳过申请/审核入参（任务码 dev-20261219-024）。 */
public final class ProductionStartSkipDTO {
    private ProductionStartSkipDTO() {}
    public record Apply(String checkCode, String reason) {}
    public record Review(String remark) {}
}
