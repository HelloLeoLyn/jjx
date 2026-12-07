package com.jjx.production.printing.kit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * 齐套/开工网版自动匹配（任务码 dev-20261207-006）。
 *
 * <p>候选仍取 005 的统一可用性口径（同版本已放行、未洗版、框可用、绷网合格、参数落在工序要求内），
 * 再按路线冻结的菲林版本收窄：绑定带版本身份（{@code versionId>0}）时只采用来源版本相同的网版；
 * 历史绑定（无版本）继续按样式解释，不伪造版本。候选唯一直接采用；多候选按固定规则
 * （来源覆盖样式最少、登记最早）取一张并回传候选数与规则，绝不静默取最新版本，也不改写历史行。</p>
 */
@Service
@RequiredArgsConstructor
public class PrintPlateMatchService {

    private final ObjectMapper json;

    /** 匹配置信度：MATCHED 采用；NO_PLATE 无已放行可用版；VERSION_MISMATCH 仅有其他/未记录版本的版。 */
    public record Match(String state, Map<String, Object> plate, Long plateVersionId, Integer plateVersionNo,
                        int candidateCount, int versionMatchedCount, int unknownVersionCount, int mismatchCount) {
        public boolean matched() {
            return plate != null;
        }
    }

    private record Candidate(Map<String, Object> plate, Map<Long, Set<Long>> versionsByStyle, int coveredStyles) {
    }

    /**
     * 匹配一个印刷行的冻结绑定（调用方已收窄为单样式时即为该样式的候选）。
     * evaluator 由调用方一次性构建，避免逐个样式回查全量网版。
     */
    public Match match(JsonNode binding, JsonNode requirements,
                       BiFunction<JsonNode, JsonNode, List<Map<String, Object>>> evaluator) {
        long requiredVersionId = binding == null ? 0 : binding.path("versionId").asLong(0);
        Set<Long> needed = new LinkedHashSet<>();
        if (binding != null) for (JsonNode style : binding.path("styles")) needed.add(style.path("styleId").asLong());
        if (needed.isEmpty()) return new Match("NO_PLATE", null, null, null, 0, 0, 0, 0);
        List<Map<String, Object>> rows = evaluator.apply(binding, requirements);
        if (rows == null || rows.isEmpty()) return new Match("NO_PLATE", null, null, null, 0, 0, 0, 0);

        List<Candidate> versionMatched = new ArrayList<>();
        int unknown = 0, mismatch = 0;
        for (Map<String, Object> row : rows) {
            Map<Long, Set<Long>> versions = versionsByStyle(row.get("sourcesJson"));
            boolean anyUnknown = false, anyMismatch = false;
            for (long styleId : needed) {
                Set<Long> found = versions.get(styleId);
                Set<Long> known = new LinkedHashSet<>();
                if (found != null) for (Long versionId : found) if (versionId != null && versionId > 0) known.add(versionId);
                if (known.isEmpty()) {
                    anyUnknown = true;
                    continue;
                }
                if (requiredVersionId > 0 && !known.contains(requiredVersionId)) anyMismatch = true;
            }
            // 历史绑定没有版本身份要求：任何已放行可用版都可解释，仍按样式口径。
            if (requiredVersionId <= 0 || (!anyUnknown && !anyMismatch)) {
                versionMatched.add(new Candidate(row, versions, coveredStyles(versions)));
            } else if (anyUnknown) {
                unknown++;
            } else {
                mismatch++;
            }
        }
        if (versionMatched.isEmpty()) {
            return new Match("VERSION_MISMATCH", null, null, null, rows.size(), 0, unknown, mismatch);
        }
        // 确定规则：先用「来源覆盖样式最少」的专用版，减少串版；同覆盖再按登记最早（plate_id 升序）。
        versionMatched.sort(Comparator.comparingInt(Candidate::coveredStyles)
                .thenComparingLong(candidate -> plateId(candidate.plate())));
        Candidate selected = versionMatched.getFirst();
        Long plateVersionId = null;
        Integer plateVersionNo = null;
        for (long styleId : needed) {
            Long versionId = firstVersion(selected.versionsByStyle().get(styleId));
            if (versionId != null) {
                plateVersionId = versionId;
                plateVersionNo = versionNo(selected.plate(), styleId);
                break;
            }
        }
        return new Match("MATCHED", selected.plate(), plateVersionId, plateVersionNo,
                rows.size(), versionMatched.size(), unknown, mismatch);
    }

    /** 网版来源里每个样式对应的菲林版本集合（历史来源没有版本，返回空集合）。 */
    Map<Long, Set<Long>> versionsByStyle(Object rawSources) {
        Map<Long, Set<Long>> result = new LinkedHashMap<>();
        if (rawSources == null) return result;
        JsonNode sources;
        try {
            sources = rawSources instanceof JsonNode node ? node : json.readTree(Objects.toString(rawSources, ""));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            return result;
        }
        if (sources == null || !sources.isArray()) return result;
        for (JsonNode source : sources) {
            long versionId = source.path("filmVersionId").asLong(0);
            for (JsonNode style : source.path("styles")) {
                long styleId = style.path("styleId").asLong(0);
                if (styleId <= 0) continue;
                result.computeIfAbsent(styleId, key -> new LinkedHashSet<>()).add(versionId);
            }
        }
        return result;
    }

    private int coveredStyles(Map<Long, Set<Long>> versionsByStyle) {
        return versionsByStyle.size();
    }

    private Long firstVersion(Set<Long> versions) {
        if (versions == null) return null;
        for (Long versionId : versions) if (versionId != null && versionId > 0) return versionId;
        return null;
    }

    private Integer versionNo(Map<String, Object> plate, long styleId) {
        try {
            JsonNode sources = json.readTree(Objects.toString(plate.get("sourcesJson"), ""));
            for (JsonNode source : sources) {
                if (source.path("filmVersionNo").asInt(0) <= 0) continue;
                for (JsonNode style : source.path("styles")) {
                    if (style.path("styleId").asLong() == styleId) return source.path("filmVersionNo").asInt();
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException | RuntimeException error) {
            return null;
        }
        return null;
    }

    private long plateId(Map<String, Object> plate) {
        Object value = plate.get("plateId");
        return value instanceof Number number ? number.longValue() : Long.MAX_VALUE;
    }
}
