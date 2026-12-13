package com.jjx.inventory.dto.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 半成品批次行（dev-20261213-026）：批次 + 库位 + 库龄。 */
@Data
@Schema(description = "半成品批次行")
public class SemiBatchRowVO {

    private Long materialId;
    private String materialCode;
    private String materialName;
    private String batchNo;
    private Long warehouseId;
    private Long locationId;
    private String locationName;
    private BigDecimal quantity;
    private LocalDateTime lastInboundTime;
    @Schema(description = "库龄（天）：按最近入库时间算，没有入库时间按创建时间")
    private Long ageDays;
}
