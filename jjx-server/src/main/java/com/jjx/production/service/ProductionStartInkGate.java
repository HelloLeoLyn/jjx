package com.jjx.production.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.ink.ColorCode;
import com.jjx.engineering.printing.ink.InkDemandQuery;
import com.jjx.engineering.printing.ink.InkKitService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;

/**
 * 开工硬条件：工单冻结规范中的每个必需色号，必须有当前工单未关闭消耗需求且被有效处理。
 * 有效覆盖只认 PLANNED 调配分配（批次有效）、POSTED 实际领用（流水未红冲）、ACTIVE 预占（未释放）。
 * 只生成需求单或部分覆盖都阻断；无油墨需求不适用；不自动创建需求、预占或调墨。
 */
@Service
@RequiredArgsConstructor
public class ProductionStartInkGate {

    public static final String CONDITION_CODE = "PRODUCTION_INK";
    public static final String CONDITION_LABEL = "油墨需求有效处理";

    private final InkKitService inkKit;
    private final InkDemandQuery inkDemands;

    /** 无油墨需求直接通过；规范未核验、需求缺失或覆盖不足时抛出 BusinessException。 */
    public void requireEffective(long orderId) {
        var required = inkKit.requiredColors(orderId);
        if (!required.verified())
            throw new BusinessException("油墨需求未核验：" + Objects.toString(required.message(), "请检查冻结规范"));
        if (required.colors() == null || required.colors().isEmpty()) return;
        var rows = inkDemands.productionOrderCoverage(orderId);
        var failures = new ArrayList<String>();
        for (var rawColor : required.colors()) {
            String color = ColorCode.normalize(rawColor);
            var own = rows.stream()
                    .filter(row -> color.equals(ColorCode.normalize(Objects.toString(row.get("colorNo"), ""))))
                    .toList();
            if (own.isEmpty()) {
                failures.add("色号 " + color + " 缺少未关闭的生产消耗需求");
                continue;
            }
            BigDecimal demand = sum(own, "demandGrams");
            BigDecimal planned = sum(own, "plannedGrams");
            BigDecimal posted = sum(own, "postedGrams");
            BigDecimal reserved = sum(own, "reservedGrams");
            BigDecimal covered = planned.add(posted).add(reserved);
            if (covered.compareTo(demand) >= 0) continue;
            failures.add("色号 " + color + " 需求 " + plain(demand) + "g，有效覆盖 " + plain(covered)
                    + "g，未覆盖 " + plain(demand.subtract(covered)) + "g（调配 " + plain(planned)
                    + "g、领用 " + plain(posted) + "g、预占 " + plain(reserved) + "g）");
        }
        if (!failures.isEmpty())
            throw new BusinessException("油墨需求未有效处理：" + String.join("；", failures));
    }

    private static BigDecimal sum(java.util.List<Map<String, Object>> rows, String key) {
        return rows.stream().map(row -> decimal(row, key)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal decimal(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal decimal) return decimal;
        return new BigDecimal(value.toString());
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
