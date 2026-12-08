package com.jjx.biz.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 变更需求明细（dev-20261207-021）：一行一个对象的变更。
 * 单头复用 biz_requirement；跨模块影响靠同一张单表达。
 */
@Data
@TableName("biz_requirement_item")
public class BizRequirementItem {
    @TableId(type = IdType.AUTO)
    private Long itemId;
    private Long requirementId;
    /** BOM/ROUTING/FILM/DRAWING/SPEC */
    private String module;
    /** ADD/UPDATE/REMOVE */
    private String action;
    /** MATERIAL/PROCESS/STYLE/DRAWING/SPEC_ITEM */
    private String targetType;
    private Long targetId;
    /** REPLACE 时替换到的目标ID */
    private Long replaceTargetId;
    private String targetLabel;
    private String field;
    /** 变更前值（UPDATE/REPLACE 时记录） */
    private String oldValue;
    private String newValue;
    private String remark;
    private Integer sortOrder;
    private String createBy;
    private LocalDateTime createTime;
}
