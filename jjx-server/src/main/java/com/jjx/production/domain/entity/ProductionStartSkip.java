package com.jjx.production.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** 开工跳过前置条件审核（任务码 dev-20261219-024）。 */
@Getter
@Setter
@TableName("production_start_skip")
public class ProductionStartSkip {
    @TableId(type = IdType.AUTO)
    private Long skipId;
    private Long orderId;
    /** SCREEN=网版，DIE=刀模。 */
    private String checkCode;
    private String reason;
    /** 0待审核/1通过/2驳回。 */
    private Integer status;
    private Long applicantId;
    private String applicantName;
    private LocalDateTime applyTime;
    private Long approverId;
    private String approverName;
    private LocalDateTime approveTime;
    private String approveRemark;
    /** 仅本次开工有效；成功开工时同事务标记，历史审核不可复用。 */
    private LocalDateTime consumedTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
