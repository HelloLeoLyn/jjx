package com.jjx.production.printing.kit;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 开工齐套闸（任务码 dev-20261201-006）。
 * 口径：只有印刷资料「已核验且存在缺片/缺版」才阻断开工；
 * 未核验（工单没有可用的规范印刷快照）或齐套预检自身故障时不阻断，保持既有开工行为。
 */
@Service
@RequiredArgsConstructor
public class PrintKitGuard {
    private final PrintKitService kit;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkKitService inks;
    @org.springframework.beans.factory.annotation.Autowired private StyleGateService styleGate;

    public void requireReadyForStart(long orderId) {
        if (styleGate != null) styleGate.requireActiveStyles(orderId);
        if (inks != null) {
            var ink = inks.checkOrder(orderId);
            if (!ink.verified()) throw new BusinessException(409, ink.message());
            if (!ink.gaps().isEmpty()) throw new BusinessException(409,"油墨不齐：缺少可用油墨的色号 "+ink.gaps().stream().map(row->String.valueOf(row.get("resourceCode"))).collect(java.util.stream.Collectors.joining("、"))+"，请先补齐再开工");
        }
        Map<String, Object> result;
        try {
            result = kit.orderKit(orderId);
        } catch (BusinessException error) {
            throw error;
        } catch (RuntimeException error) {
            return; // 预检故障不阻断开工：缺口台账另有 recheck 兜底
        }
        if("RETIRED".equals(result.get("bindingModel")))throw new BusinessException(410,"规范仍绑定已退役印刷版本，请按菲林档案重新定版");
        if (!Boolean.TRUE.equals(result.get("verified"))) {
            if("FILM".equals(result.get("bindingModel")))throw new BusinessException(409,"新模型规范印刷快照未核验，不能开工");
            return;
        }
        Object raw = result.get("gaps");
        if (!(raw instanceof List<?> gaps) || gaps.isEmpty()) return;
        int screen = 0, film = 0;
        for (Object item : gaps) {
            if (!(item instanceof Map<?, ?> gap)) continue;
            Object type = gap.get("resourceType");
            if ("SCREEN_PLATE".equals(type)) screen++;
            else if ("FILM_COPY".equals(type)) film++;
        }
        if (screen + film > 0)
            throw new BusinessException(409, "印刷资料不齐（样式口径）：缺网版覆盖的样式 " + screen + " 个、缺可用菲林片的样式 " + film + " 个，请先补齐再开工");
    }
}
