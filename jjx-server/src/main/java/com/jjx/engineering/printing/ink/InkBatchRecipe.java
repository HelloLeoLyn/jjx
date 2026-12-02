package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** 配方百分比与总重的唯一计算实现；当前原料真源为子表，快照保存当时结果。 */
public final class InkBatchRecipe {
    private InkBatchRecipe() {}
    public static void enrich(ObjectNode batch,ArrayNode materials) {
        BigDecimal total=BigDecimal.ZERO;
        for(var item:materials) total=total.add(item.path("weight").decimalValue());
        BigDecimal sum=BigDecimal.ZERO;
        for(int i=0;i<materials.size();i++) {
            var item=(ObjectNode)materials.get(i);
            BigDecimal percent=i==materials.size()-1?new BigDecimal("100.0000").subtract(sum):item.path("weight").decimalValue().multiply(new BigDecimal("100")).divide(total,4,RoundingMode.DOWN);
            item.put("percentage",percent);sum=sum.add(percent);
        }
        batch.set("materials",materials);batch.put("totalGrams",total);
    }
}
