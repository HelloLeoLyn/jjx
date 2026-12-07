package com.jjx.product.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 产品路线明细VO（包含工序完整信息）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EngineeringRoutingItemVO {

    // ==================== 路线明细字段 ====================
    /** 新模型绑定：印刷菲林档案（可空，有值时优先于 artworkVersionId 展示）。 */
    private Long filmId;
    /** 新模型绑定：该行使用的样式快照 JSON（可空）。 */
    private String filmStyleJson;
    /** 提交/审批时冻结的菲林版本（草稿与历史行为空）。 */
    private Long filmVersionId;
    private Integer filmVersionNo;
    private String filmVersionJson;

    private Long itemId;
    private Long routingId;

    // ==================== 组合字段 ====================
    private Long groupId;
    private Integer groupOrder;
    private String groupName;
    /** 2026-09-05 父子结构：父行 parentId=null；组合作业项挂父行 */
    private Long parentId;

    /** 2026-09-05 父子结构：父行的组合作业项（回显组树） */
    private java.util.List<EngineeringRoutingItemVO> children;

    // ====================================================

    private Integer processOrder;
    /** 组（workflow）序号：同组内 processOrder 从 1 递增（历史档案按 面板/上线/下线 分组，2026-09-29 用户拍板 B） */
    private Integer workflowSeq;
    private BigDecimal customLaborHours;
    private BigDecimal customMachineHours;
    private String customProcessParams;
    private String description;
    private String workInstruction;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    // ==================== 标准工序字段（直接平铺） ====================
    private Long processId;
    /** 大类：ASSEMBLY冲型组装/PRINT印刷（2026-08-12） */
    private String majorCategory;
    private String processCode;
    private String processName;
    private String processType;
    private String processTypeName;
    private String processCategory;
    private String processCategoryName;

    /** 印刷工序绑定的图案版本（P08，dev-20261125-014） */
    private Long artworkVersionId;
    private Long defaultPlateId;
    private String defaultPlateNo;
    private String defaultFrameNo;
    private String printRequirements;
    private String artworkNo;
    private String artworkName;
    private String artworkVersionNo;
    private BigDecimal standardLaborHours;
    private BigDecimal standardMachineHours;
    private String processParamTemplate;
    private String skillRequirement;
    private String equipmentType;
    private String qualityStandard;
    private Integer isEnabled;
    private String isEnabledName;
    private Integer displayOrder;
    private String icon;

    // ==================== 下标/依赖/可选（批次1新增） ====================
    private Integer indexNumber;
    private String precondition;
    private String preconditionDisplay;
    private Integer isOptional;
    /** 标准工序是否带下标（平铺自 standard_process.has_index） */
    private Integer hasIndex;
    /** 标准工序是否常规携带实例作业说明 */
    private Integer hasWorkInstruction;
}
