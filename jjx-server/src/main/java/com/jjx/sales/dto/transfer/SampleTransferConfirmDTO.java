package com.jjx.sales.dto.transfer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 打样转标准-确认转移DTO
 * 接收前端编辑后的标准数据（工序映射 + 物料映射），直接落库生成新版本 BOM/Routing
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SampleTransferConfirmDTO {

    /** 样品单ID */
    private Long orderId;
    /** 每轮只有一个归档方案，confirmedSchemeId必须等于选定roundId。 */
    private Long confirmedSchemeId;
    private Long roundId;
    private Long targetProductId;
    private String requestId;

    /** 工序映射列表（前端编辑后的标准工序选择，含顺序/组合信息） */
    private List<ProcessMapping> processMappings;

    /** 物料映射列表（前端编辑后的标准物料选择，每物料一行） */
    private List<MaterialMapping> materialMappings;
    /** 自动匹配模式下，用户对每条材料确认的单一BOM项目。 */
    private List<MaterialProjectSelection> materialProjects;
    @Data
    public static class MaterialProjectSelection {
        private String rowKey;
        private Long processId;
        private Boolean isCommon;
    }

    /**
     * 工序映射项
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true) // 前端会传 hasIndex/indexNumber/icon 等展示字段，忽略不报错
    public static class ProcessMapping {
        /** 打样工序记录ID（新增工序为 null） */
        private Long sampleProcessId;
        private String majorCategory;
        private Long artworkVersionId;
        private Long filmId;
        private String filmStyleJson;
        private Long defaultPlateId;
        private String printRequirements;
        /** 选择的标准工序ID（必填） */
        private Long stdProcessId;
        /** 工序名称（冗余展示） */
        private String processName;
        /** 全局顺序（前端排好） */
        private Integer processOrder;
        /** 组合ID（前端临时负数，同一组合共享；null=独立工序） */
        private Long groupId;
        /** 组合序号 */
        private Integer groupOrder;
        /** 组合名称（如"面板组"） */
        private String groupName;
        /** 工序类别（MAIN/PREPARATION/FINISHING/QUALITY） */
        private String processCategory;
        /** 工艺说明 */
        private String processNote;
        /** 独立工序自身备注，或同一组合整道工序备注 */
        private String remark;
        /** 定制工艺参数 JSON（2026-08-12 印刷工序透传：{printName,colorNo,inkNo,screenNo}） */
        private String customProcessParams;
        /** 耗时（分钟） */
        private Integer durationMinutes;
        /** 下标数字（DEV-777：打样下标透传到工艺路线） */
        private Integer indexNumber;
    }

    /**
     * 物料映射项
     */
    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MaterialMapping {
        /** 前端行标识：sourceProcessId_index */
        private String rowKey;
        /** 来源打样工序ID */
        private Long sourceProcessId;
        /** 来源打样工序名称（BOM 明细 layer 用） */
        private String sourceProcessName;
        /** 选择的标准物料ID（必填） */
        private Long materialId;
        /** 物料名称（冗余展示） */
        private String materialName;
        /** 规格 */
        private String spec;
        private Long processId;
        private Boolean isCommon;
        private BigDecimal moduleQty;
        /** 跳距，正整数mm；历史未填为null。 */
        private String split;
        private BigDecimal baseQty;
        private List<Long> projectIds;
        /** 用量 */
        private BigDecimal qty;
        /** 单位 */
        private String unit;
    }
}
