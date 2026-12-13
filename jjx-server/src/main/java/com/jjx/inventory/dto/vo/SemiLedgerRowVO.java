package com.jjx.inventory.dto.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 半成品台账行（dev-20261213-026）：收/发/结存三栏，结存由流水与库存行派生。 */
@Data
@Schema(description = "半成品台账行")
public class SemiLedgerRowVO {

    private Long materialId;
    private String materialCode;
    private String materialName;
    @Schema(description = "机种编码")
    private String productCode;
    @Schema(description = "机种名称")
    private String productName;
    private String unit;
    private BigDecimal opening;
    private BigDecimal inboundQuantity;
    private BigDecimal outboundQuantity;
    private BigDecimal closing;
    private LocalDateTime lastMovementTime;
}
