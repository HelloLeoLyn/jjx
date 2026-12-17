package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 打样油墨来源策略：真实样品单 + 当前轮次 + 印刷工序，三者为同一来源；
 * 来源只读模型负责查询，本类只做归属/状态/色号校验，不保存第二份来源。
 */
@Component
@RequiredArgsConstructor
public class InkSampleSourcePolicy {
    private final InkSampleSourceQuery query;
    private final ObjectMapper json;

    public record Context(long sampleOrderId, String sampleOrderNo, int roundNo, long processId,
                          String processName, Set<String> colors) {}

    /** 新建需求/预占/领用前校验：仅工程打样中、当前轮次、该单的印刷工序。 */
    public Context requireOperable(long sampleOrderId, Integer roundNo, Long processId) {
        if (sampleOrderId <= 0 || roundNo == null || roundNo <= 0 || processId == null || processId <= 0)
            throw new BusinessException("打样需求须提供样品单、轮次和印刷工序");
        Map<String, Object> sample = query.sampleOrder(sampleOrderId);
        if (sample == null) throw new BusinessException("样品单不存在或已删除");
        Object status = sample.get("sampleStatus");
        if (!(status instanceof Number statusNumber)
                || statusNumber.intValue() != SampleOrderStatusEnum.ENGINEERING.getValue())
            throw new BusinessException("仅工程打样中的样品单可发起或推进打样油墨");
        Object currentRound = sample.get("sampleRound");
        int current = currentRound instanceof Number roundNumber ? roundNumber.intValue() : 1;
        if (roundNo != current) throw new BusinessException("打样油墨只能操作当前轮次");
        Map<String, Object> process = query.printProcess(sampleOrderId, roundNo, processId);
        if (process == null) throw new BusinessException("印刷工序不存在或不属于该样品单当前轮次");
        Set<String> colors = colors(process);
        if (colors.isEmpty()) throw new BusinessException("该印刷工序未设置已建档色号，不能发起或领用油墨");
        return new Context(sampleOrderId, Objects.toString(sample.get("orderNo"), ""), roundNo, processId,
                Objects.toString(process.get("processName"), ""), colors);
    }

    public void requireColor(Context context, String color) {
        if (color == null || !context.colors().contains(ColorCode.normalize(color)))
            throw new BusinessException("色号不属于该打样印刷工序，请先在方案中确定色号");
    }

    public void requireActiveColor(String color) {
        query.requireActiveColor(color);
    }

    /**
     * 需求头来源校验：新来源必须完整；旧版仅登记 source_no 的打样/手工需求保留兼容。
     * 返回 null 表示无需校验（生产/手工/旧版打样）。
     */
    public Context requireOperableSource(Map<String, Object> head) {
        if (!InkDemandCommands.Source.ENGINEERING_SAMPLE.name().equals(head.get("source_type"))) return null;
        if (head.get("source_id") == null) return null;
        Long round = number(head.get("source_round_no"));
        Long process = number(head.get("source_process_id"));
        Long sourceId = number(head.get("source_id"));
        if (sourceId == null || round == null || process == null)
            throw new BusinessException("打样需求缺少样品单、轮次或印刷工序");
        return requireOperable(sourceId, round.intValue(), process);
    }

    /** 打样需求分配只能关联同一单/轮次/工序/需求行/罐/色号的真实打样领用流水。 */
    public void requireUsageMatches(Map<String, Object> head, Map<String, Object> line, long batchId,
                                    String requestId) {
        if (!InkDemandCommands.Source.ENGINEERING_SAMPLE.name().equals(head.get("source_type"))) return;
        if (head.get("source_id") == null) return;
        Map<String, Object> usage = query.usageByRequest(requestId);
        if (usage == null) throw new BusinessException("未找到对应的打样用墨记录");
        if (!"USE".equals(Objects.toString(usage.get("usageKind"), "")))
            throw new BusinessException("只能关联打样领用流水");
        if (!InkDemandCommands.Source.ENGINEERING_SAMPLE.name().equals(usage.get("sourceType"))
                || !Objects.equals(number(head.get("source_id")), number(usage.get("sourceId")))
                || !Objects.equals(number(head.get("source_round_no")), number(usage.get("sourceRoundNo")))
                || !Objects.equals(number(head.get("source_process_id")), number(usage.get("sourceProcessId")))
                || !Objects.equals(number(line.get("line_id")), number(usage.get("demandLineId"))))
            throw new BusinessException("打样用墨记录不属于该需求行对应的样品单/轮次/工序");
        if (!Objects.equals(number(usage.get("batchId")), batchId))
            throw new BusinessException("打样用墨记录的油墨罐与本次分配不一致");
        String lineColor = ColorCode.normalize(Objects.toString(line.get("color_no"), ""));
        if (!lineColor.equals(ColorCode.normalize(Objects.toString(usage.get("colorNo"), ""))))
            throw new BusinessException("打样用墨记录的色号与需求行不一致");
    }

    public Map<String, Object> requireSampleExists(long sampleOrderId) {
        Map<String, Object> sample = query.sampleOrder(sampleOrderId);
        if (sample == null) throw new BusinessException("样品单不存在或已删除");
        return sample;
    }

    private Set<String> colors(Map<String, Object> process) {
        Set<String> result = new TreeSet<>();
        JsonNode custom = parse(process.get("customProcessParams"));
        if (custom != null && custom.isObject()) {
            add(result, custom.path("colorNo"));
            add(result, custom.path("inkColor"));
        }
        JsonNode requirements = parse(process.get("printRequirements"));
        if (requirements != null && requirements.isObject()) {
            add(result, requirements.path("colorNo"));
            add(result, requirements.path("inkColor"));
            JsonNode styles = requirements.path("styles");
            if (styles.isArray()) for (JsonNode style : styles) {
                add(result, style.path("inkColor"));
                add(result, style.path("colorNo"));
            }
        }
        return result;
    }

    private void add(Set<String> result, JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return;
        String value = ColorCode.normalize(node.asText(""));
        if (!value.isEmpty()) result.add(value);
    }

    private JsonNode parse(Object raw) {
        if (raw == null) return null;
        try {
            if (raw instanceof JsonNode node) return node;
            String text = Objects.toString(raw, "").trim();
            return text.isEmpty() ? null : json.readTree(text);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Long number(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(Objects.toString(raw, ""));
        } catch (Exception e) {
            return null;
        }
    }
}
