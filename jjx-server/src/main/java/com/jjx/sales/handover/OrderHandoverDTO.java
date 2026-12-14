package com.jjx.sales.handover;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 订单交接确认保存请求（dev-20261213-003）。 */
@Data
public class OrderHandoverDTO {
    private String note;
    @Valid
    @NotEmpty(message = "订单明细不能为空")
    private List<Item> items;

    @Data
    public static class Item {
        @NotNull
        private Long itemId;
        /** 0 不打样 / 1 需打样；已生成/失败状态由审核后自动写回。 */
        private Integer needSample;
        /** 交接确认选择的工程承接人；空表示按责任矩阵派发。 */
        private Long engineerId;
        private String engineerName;
    }
}
