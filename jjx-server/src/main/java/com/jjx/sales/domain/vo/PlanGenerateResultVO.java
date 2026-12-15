package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 生成生产计划动作结果（PLAN 已保留，资源占用失败只体现在状态里，dev-20261215-004）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlanGenerateResultVO {
    private Long orderId;
    private String orderNo;
    private int planCount;
    private String kitStatus;
    private Integer kitShortageCount;
    private String kitCheckError;
    private String stockReserveStatus;
    private String stockReserveError;
    private String materialReserveStatus;
    private String materialReserveError;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime resourceAttemptTime;
}
