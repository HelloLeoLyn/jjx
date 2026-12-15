package com.jjx.sales.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 生产计划资源占用明细（齐套/成品预留/原料占用，dev-20261215-004）。 */
@Data
public class PlanResourceDetailVO {
    private Long salesOrderId;
    private String salesOrderNo;
    private String kitStatus;
    private Integer kitShortageCount;
    private String kitCheckError;
    private String stockReserveStatus;
    private String stockReserveError;
    private List<Map<String, Object>> stockReserveItems;
    private String materialReserveStatus;
    private String materialReserveError;
    private List<Map<String, Object>> materialReserveItems;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime resourceAttemptTime;
    /** 只读齐套预览（含成品/原料缺口）；失败时为空。 */
    private Map<String, Object> shortagePreview;
}
