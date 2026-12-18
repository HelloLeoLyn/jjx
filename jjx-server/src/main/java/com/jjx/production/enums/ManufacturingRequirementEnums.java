package com.jjx.production.enums;

/** 制造需求与供给的共享状态；不替代采购/工单审批状态机。 */
public final class ManufacturingRequirementEnums {
    private ManufacturingRequirementEnums() {}
    public enum RequirementStatus { CONFIRMED, CANCELLED, INVALIDATED, SAVED }
    public enum AllocationStatus { ACTIVE, CONSUMED, RELEASED, TRANSFERRED }
    public enum SupplyType { STOCK, PURCHASE, PRODUCTION }
    public enum DocumentType { PURCHASE, PRODUCTION }
}
