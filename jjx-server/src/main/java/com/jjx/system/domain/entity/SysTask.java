package com.jjx.system.domain.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("sys_task")
public class SysTask {
    @TableId(type = IdType.AUTO)
    private Long taskId;

    private String taskCode;

    private String taskType;

    /** 看板模块: office/emergency/production/dev */
    private String kanbanModule;

    private String title;

    private String description;

    private String bizType;

    private Long bizId;

    private Long assigneeId;

    private String assigneeName;

    private Long assignRole;

    private Integer status;

    private String priority;

    private String sourceEvent;

    /** 异步事件投递去重键（dev-20261215-003，同一 outbox 事件重试不重复建任务） */
    private String dedupeKey;

    /** 从事件配置读取，不增加任务表第二份路径配置。 */
    @TableField(exist = false)
    private String jumpPath;

    private Long sourceId;

    private Long resultId;

    private String resultType;

    private LocalDateTime startTime;

    private LocalDate deadline;

    private LocalDateTime completedTime;

    private String createBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    private String updateBy;

    @TableField(fill = FieldFill.UPDATE)
    private LocalDateTime updateTime;

    private String remark;
    /** 验收用例 TC 列表（逗号分隔，如 TC-588,TC-591）——任务1320 */
    private String testCases;
}
