package com.jjx.production.printing.kit;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 开工资源提醒（任务码 dev-20261201-006；dev-20261217-021 最终口径）。
 * <p>只有作业规范版本已发布才阻断开工；网版、油墨、菲林、样式、刀模等资源全部只提醒、不阻断。
 * 原先对网版/油墨/菲林的硬拦截改为返回预警清单，由开工事务记录日志。</p>
 */
@Service
@RequiredArgsConstructor
public class PrintKitGuard {
    private final PrintKitService kit;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.ink.InkKitService inks;
    @org.springframework.beans.factory.annotation.Autowired private StyleGateService styleGate;

    /** 开工跳过核对：返回当前未通过的网版/刀模项（油墨/菲林/样式仍只提醒，不进跳过）。 */
    public List<StartSkipCheck> failedForStart(long orderId) {
        List<StartSkipCheck> failures = new ArrayList<>();
        try {
            Map<String, Object> result = kit.orderKit(orderId);
            Object raw = result.get("gaps");
            int screen = 0;
            if (raw instanceof List<?> gaps) {
                for (Object item : gaps) {
                    if (item instanceof Map<?, ?> gap && "SCREEN_PLATE".equals(gap.get("resourceType"))) screen++;
                }
            }
            if (screen > 0)
                failures.add(new StartSkipCheck("SCREEN", "网版",
                        "网版未通过：缺网版覆盖的样式 " + screen + " 项"));
            else if ("RETIRED".equals(result.get("bindingModel")))
                failures.add(new StartSkipCheck("SCREEN", "网版", "网版未通过：规范仍绑定已退役印刷版本"));
            else if (!Boolean.TRUE.equals(result.get("verified"))) {
                Object message = result.get("verificationMessage");
                failures.add(new StartSkipCheck("SCREEN", "网版",
                        "网版未通过：" + (message == null ? "规范印刷资料未核验" : String.valueOf(message))));
            }
        } catch (RuntimeException error) {
            failures.add(new StartSkipCheck("SCREEN", "网版", "网版预检失败：" + error.getMessage()));
        }
        try {
            var dieWarnings = kit.dieWarningsForOrder(orderId);
            if (dieWarnings != null && !dieWarnings.isEmpty())
                failures.add(new StartSkipCheck("DIE", "刀模", String.join("；", dieWarnings)));
        } catch (RuntimeException error) {
            failures.add(new StartSkipCheck("DIE", "刀模", "刀模预检失败：" + error.getMessage()));
        }
        return failures;
    }

    public record StartSkipCheck(String code, String label, String message) {}

    /** 收集开工资源提醒（只读，不抛阻断异常）。 */
    public List<String> warningsForStart(long orderId) {
        List<String> warnings = new ArrayList<>();
        if (styleGate != null) {
            warnings.addAll(styleGate.disabledStyleWarnings(orderId));
        }
        if (inks != null) {
            var ink = inks.checkOrder(orderId);
            if (!ink.verified()) {
                warnings.add("油墨需求未核验" + (ink.message() == null ? "" : "：" + ink.message()));
            } else if (!ink.gaps().isEmpty()) {
                warnings.add("油墨不齐：缺少可用油墨的色号 "
                        + ink.gaps().stream().map(row -> String.valueOf(row.get("resourceCode")))
                        .collect(java.util.stream.Collectors.joining("、"))
                        + "，请先补齐再开工（仅提醒，不阻断）");
            }
        }
        Map<String, Object> result;
        try {
            result = kit.orderKit(orderId);
        } catch (BusinessException error) {
            warnings.add("印刷资源预检失败：" + error.getMessage());
            return warnings;
        } catch (RuntimeException error) {
            warnings.add("印刷资源预检失败：" + error.getMessage());
            return warnings;
        }
        if ("RETIRED".equals(result.get("bindingModel"))) {
            warnings.add("规范仍绑定已退役印刷版本，请按菲林档案重新定版（仅提醒，不阻断）");
        }
        if (!Boolean.TRUE.equals(result.get("verified"))) {
            Object message = result.get("verificationMessage");
            if ("FILM".equals(result.get("bindingModel"))) {
                warnings.add("新模型规范印刷快照未核验，不能判定资源齐套"
                        + (message == null ? "" : "：" + message) + "（仅提醒，不阻断开工）");
            } else if (message != null) {
                warnings.add(String.valueOf(message) + "（仅提醒，不阻断开工）");
            }
        }
        Object raw = result.get("gaps");
        if (!(raw instanceof List<?> gaps) || gaps.isEmpty()) return warnings;
        int screen = 0, film = 0, versionMismatch = 0;
        for (Object item : gaps) {
            if (!(item instanceof Map<?, ?> gap)) continue;
            Object type = gap.get("resourceType");
            if ("SCREEN_PLATE".equals(type)) {
                screen++;
                if ("VERSION_MISMATCH".equals(gap.get("state"))) versionMismatch++;
            } else if ("FILM_COPY".equals(type)) film++;
        }
        if (screen + film > 0) {
            String mismatch = versionMismatch > 0
                    ? "（其中 " + versionMismatch + " 个仅存在其他版本或来源版本未记录的网版，未自动采用）" : "";
            warnings.add("印刷资料不齐（样式口径）：缺网版覆盖的样式 " + screen
                    + mismatch + "、缺可用菲林片的样式 " + film + "（仅提醒，不阻断开工）");
        }
        return warnings;
    }

    /** 保留旧方法名供调用方兼容：不再抛异常，只返回预警清单并存日志。 */
    public void requireReadyForStart(long orderId) {
        warningsForStart(orderId);
    }
}
