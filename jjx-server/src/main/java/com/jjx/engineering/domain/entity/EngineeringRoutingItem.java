package com.jjx.engineering.domain.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.jjx.product.domain.entity.ProductStandardProcess;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 产品路线明细实体类
 */
@Data
@TableName("engineering_routing_item")
public class EngineeringRoutingItem {

    @TableId(value = "detail_id", type = IdType.AUTO)
    private Long itemId;

    /**
     * 路线ID
     */
    private Long routingId;

    // ==================== 组合字段 ====================

    /**
     * 组合ID（同一组合的工序共享此ID，NULL表示独立工序）
     */
    private Long groupId;

    /**
     * 组合顺序
     */
    private Integer groupOrder;

    /** 2026-09-05 父子结构：组合工序的作业项挂父行（父行 parent_id=null）；独立工序仅父行 */
    private Long parentId;

    /**
     * 组合名称
     */
    private String groupName;

    // ================================================

    /**
     * 标准工序ID
     */
    private Long processId;

    /**
     * 工序顺序
     */
    private Integer processOrder;

    /**
     * 定制人工工时
     */
    private BigDecimal customLaborHours;

    /**
     * 定制机器工时
     */
    private BigDecimal customMachineHours;

    /** 标准工价（元/工时，059人工成本核算） */
    private BigDecimal standardWage;

    /**
     * 定制工艺参数
     */
    private String customProcessParams;

    /**
     * 工序说明
     */
    private String description;

    /** 作业说明（显示在工序名称下方） */
    private String workInstruction;

    /** 独立工序自身备注，或复合父工序的整道备注 */
    private String remark;

    /**
     * 工序类别（字典表 process_category）
     */
    private String processCategory;

    /** 组（workflow）序号：同组内 process_order 从 1 递增，组按路线内出现顺序编号 1..N。
     *  唯一键 uk_routing_workflow_process = (routing_id, workflow_seq, process_order)（2026-09-29 用户拍板 B）。 */
    private Integer workflowSeq;


    /**
     * 大类：ASSEMBLY冲型组装/PRINT印刷（2026-08-12）
     */
    private String majorCategory;

    /**
     * 下标数字（带下标工序的下标值，如4显示为④）
     */
    private Integer indexNumber;

    /**
     * 前置依赖标识（如 PANEL_4=面板④）
     */
    private String precondition;

    /**
     * 前置依赖显示名（如：面板④ 面板冲型）
     */
    private String preconditionDisplay;

    /**
     * 可选工序：0-必做,1-可选
     */
    private Integer isOptional;

    /** 印刷工序绑定的图案版本（P08，dev-20261125-014） */
    private Long artworkVersionId;
    /** 新模型档案ID（阶段二绑定位，可空；旧 artworkVersionId 保留）。 */
    private Long filmId;
    /** 该印刷行的样式集合快照 JSON（可空）。 */
    private String filmStyleJson;
    /** 提交/审批时冻结的菲林版本ID；草稿与历史行为空（dev-20261207-004）。 */
    private Long filmVersionId;
    /** 冻结菲林版本号，展示用；版本快照才是真源。 */
    private Integer filmVersionNo;
    /** 冻结的 FILM_VERSION 快照（model/versionId/versionNo/styles）。 */
    private String filmVersionJson;
    /** 工程建议版可空；实际生产用版单独记录。 */
    private Long defaultPlateId;
    /** 独立印刷要求 JSON：position、meshMin/Max、tensionMin/Max（N/cm）。 */
    private String printRequirements;

    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    // ==================== 非数据库字段 ====================

    /**
     * 标准工序信息
     */
    @TableField(exist = false)
    private ProductStandardProcess standardProcess;

    /**
     * 工序名称（冗余自标准工序/印刷自定义工序，2026-08-27 修复：此前误标 exist=false
     * 导致查询不映射该列，工单生成 execution 时 process_name 透传为 null）
     */
    private String processName;

    /**
     * 工序类型
     */
    @TableField(exist = false)
    private String processType;
}
