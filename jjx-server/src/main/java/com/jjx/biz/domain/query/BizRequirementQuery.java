package com.jjx.biz.domain.query;

import lombok.Data;

import java.time.LocalDate;

/**
 * 需求单查询参数
 */
@Data
public class BizRequirementQuery {
    private String requirementNo;
    private String requirementType;
    private Integer requirementStatus;
    private String title;
    private String source;
    private String bizNo;
    private String changeType;
    /** 变更业务类型 */
    private String bizCategory;
    /** 指派给（被处理人）；“待我处理”按当前用户过滤 */
    private Long assigneeId;
    private LocalDate startDate;
    private LocalDate endDate;
}
