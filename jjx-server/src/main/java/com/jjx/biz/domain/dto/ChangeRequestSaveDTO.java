package com.jjx.biz.domain.dto;

import lombok.Data;

import java.util.List;

/**
 * 变更需求保存入参（dev-20261207-021）：来源样品需求单 + 多模块明细。
 * 明细一行只表达一个对象的变更。
 */
@Data
public class ChangeRequestSaveDTO {
    /** 来源样品需求单（sales_order.order_id） */
    private Long orderId;
    private String title;
    /** IMMEDIATE 立即 / USE_UP 旧料用完 / BY_DATE 按日期；首版仅登记 */
    private String cutoverMode;
    private String remark;
    private List<Item> rows;

    @Data
    public static class Item {
        /** BOM/ROUTING/FILM/DRAWING/SPEC */
        private String module;
        /** ADD/UPDATE/REMOVE */
        private String action;
        private String targetType;
        private Long targetId;
        private String targetLabel;
        private String field;
        private String newValue;
        private String remark;
    }
}
