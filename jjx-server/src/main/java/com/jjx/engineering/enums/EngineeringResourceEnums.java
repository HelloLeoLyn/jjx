package com.jjx.engineering.enums;

public final class EngineeringResourceEnums {
    private EngineeringResourceEnums() {}

    public enum ResourceType { FILM, SCREEN_FRAME, SCREEN_PLATE, DIE }
    public enum ScreenFrameStatus { EMPTY, PLATED, MAINTENANCE, SCRAPPED }
    public enum ScreenPlateStatus { ACTIVE, WASHED, VOID }
    public enum DieStatus { AVAILABLE, MAINTENANCE, STOPPED, REPLACED, SCRAPPED }

    /** 刀模使用记录状态（dev-20261202-008）：在借 / 已归还。 */
    public enum DieManagementMode { SET, SINGLE }
    public enum DieMemberStatus { AVAILABLE, MAINTENANCE, MISSING }
    public enum DieUsageStatus { BORROWED, RETURNED }
    public enum ActionType { PLATE, WASH, REPAIR, REMAKE, STOP, ENABLE, SCRAP, BORROW, RETURN, LINK_PRODUCT, UNLINK_PRODUCT, UPDATE_SET }
}
