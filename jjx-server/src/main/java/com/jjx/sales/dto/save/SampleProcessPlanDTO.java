package com.jjx.sales.dto.save;

import lombok.Data;

import java.util.List;

/**
 * 打样工序计划保存DTO（方案A：多选作业项目形成打样计划）
 * 整单保存：覆盖当前轮次的工序计划
 */
@Data
public class SampleProcessPlanDTO {

    /**
     * 打样轮次（缺省取样品单当前轮次）
     */
    private Integer roundNo;
    private com.fasterxml.jackson.databind.JsonNode sources;
    /** Same order as standaloneMaterials; null retains legacy references. */
    private java.util.List<String> standaloneDieBindings;

    /** 工程备注：null兼容旧调用方不修改；空字符串表示清空，与方案一起保存。 */
    private String engineeringNote;

    /**
     * 工序计划项列表（有序，按列表顺序）；null不改计划，空列表清空当前轮次
     */
    private List<Item> items;

    /** BOM直接新增的独立材料，null兼容旧客户端，空列表表示清空。 */
    private List<com.jjx.sales.domain.entity.SalesSampleBom> standaloneMaterials;

    /**
     * 单道工序计划项
     */
    @Data
    public static class Item {

        /** 工序记录ID（编辑已有计划时传入，新增为null） */
        private Long processId;

        /**
         * 关联作业项目(标准工序)ID，null=自定义工序
         */
        private Long stdProcessId;

        /**
         * 下标数字（带下标作业项目的下标值，如4=④）
         */
        private Integer indexNumber;

        /**
         * 工序顺序（同一卡片多个作业项目传相同值，缺省按列表顺序）
         */
        private Integer processOrder;

        /**
         * 卡片项目结构（PANEL/UP_LINE/DOWN_LINE/OTHER，卡片级主结构）
         */
        private String processCategory;

        /**
         * 一级大类：ASSEMBLY冲型组装/PRINT印刷（dev-20260811-009）
         */
        private String majorCategory;

        /**
         * 定制工艺参数(JSON, 印刷: {printName,colorNo,inkNo,screenNo})（dev-20260811-009）
         */
        private String customProcessParams;
        private String dieBindingJson;
        private Long artworkVersionId;
        private Long defaultPlateId;
        private String printRequirements;
        private Long filmId;
        private String filmStyleJson;

        /**
         * 工序名称（作业项目名或自定义工序名）
         */
        private String processName;

        /**
         * 材料JSON（[{name,spec,qty,unit,materialId,materialCode}]，可多选）
         */
        private String materials;

        /**
         * 工艺说明/描述
         */
        private String processNote;

        /**
         * 整道单工序或复合父工序备注
         */
        private String remark;

        /**
         * 状态：0待做 1进行中 2完成
         */
        private Integer status;
    }
}
