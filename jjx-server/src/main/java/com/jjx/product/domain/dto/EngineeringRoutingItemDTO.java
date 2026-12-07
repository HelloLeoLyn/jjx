package com.jjx.product.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 产品路线明细 DTO
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class EngineeringRoutingItemDTO {

    /**
     * 明细ID（新增时为 null，修改时有值）
     */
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
     * 工序名称（2026-09-05 补：父子结构组合壳/印刷自定义行依赖 process_name 落库，转工单 execution 名取自父行）
     */
    private String processName;

    /**
     * 大类：ASSEMBLY冲型组装/PRINT印刷（2026-08-12）
     */
    private String majorCategory;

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

    /**
     * 定制工艺参数
     */
    private String customProcessParams;

    /**
     * 工序说明
     */
    private String description;

    /** 作业说明（与业务描述分离） */
    private String workInstruction;

    /** 独立工序自身备注，或复合父工序的整道备注 */
    private String remark;

    /**
     * 工序类别（字典表 process_category）
     */
    private String processCategory;

    /**
     * 下标数字（带下标工序的下标值）
     */
    private Integer indexNumber;

    /**
     * 前置依赖标识（如 PANEL_4）
     */
    private String precondition;

    /**
     * 前置依赖显示名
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
    /** 冻结的菲林版本（提交/审批时由服务端写入，保存时忽略客户端值）。 */
    private Long filmVersionId;
    private Integer filmVersionNo;
    private String filmVersionJson;
    private Long defaultPlateId;
    private String printRequirements;

    /** 2026-09-05 父子结构：子行挂父行（父行 parentId=null） */
    private Long parentId;

    /** 2026-09-05 父子结构：父行的组合作业项（保存时后端展开落子行） */
    private java.util.List<EngineeringRoutingItemDTO> children;
}
