package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * 打样印刷行的独立样式绑定（任务码 dev-20261215-015）。
 * 标准工艺路线入口允许只选一个菲林样式、不关联菲林档案；保存时仍由服务端按样式主数据捕获快照，
 * 执行时只读取已存快照，不回查当前样式去改写历史。
 */
@Service
@RequiredArgsConstructor
public class FilmStyleBindingService {
    private final FilmEngineeringService bindings;
    private final FilmEngineeringQuery query;
    private final FilmEngineeringRepository repository;
    private final ObjectMapper json;

    private void require(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }

    /** 是否为标准入口生成的独立样式快照（model=STYLE，无 filmId）。 */
    public boolean isStandalone(String raw) {
        if (raw == null || raw.isBlank()) return false;
        JsonNode snapshot = bindings.parse(raw);
        return snapshot != null && snapshot.isObject() && "STYLE".equals(snapshot.path("model").asText());
    }

    /** 新建打样绑定时按当前样式主数据拍快照；每行且仅一个样式。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public ObjectNode capture(String raw, String requirements) {
        JsonNode snapshot = bindings.parse(raw);
        require(snapshot != null && snapshot.isObject() && "STYLE".equals(snapshot.path("model").asText()),
                "打样菲林样式快照格式异常");
        JsonNode selected = snapshot.path("styles");
        require(selected.isArray() && selected.size() == 1, "打样印刷行必须选择一个菲林样式");
        JsonNode item = selected.get(0);
        long styleId = item.path("styleId").asLong();
        require(item.path("styleId").isIntegralNumber() && styleId > 0, "菲林样式ID无效");
        repository.lockStyles(List.of(styleId));
        var styles = query.styles(List.of(styleId));
        require(styles.size() == 1, "菲林样式不存在");
        var statuses = query.stylesByIds(List.of(styleId));
        require(statuses.size() == 1
                        && FilmEngineeringQuery.bindable(Objects.toString(statuses.getFirst().get("status"), "")),
                "停用或作废样式不能用于新的打样绑定");
        var source = styles.getFirst();
        ObjectNode result = json.createObjectNode().put("model", "STYLE");
        ObjectNode style = result.putArray("styles").addObject();
        for (String key : List.of("styleId", "styleNo", "name", "colorNo", "printSide", "printOptions", "finish", "mesh"))
            style.set(key, json.valueToTree(source.get(key)));
        String ink = Objects.toString(source.get("colorNo"), "");
        if (item.has("inkColor")) {
            require(item.path("inkColor").isTextual() && item.path("inkColor").asText().length() <= 100,
                    "样式色号须为100字以内文本");
            ink = item.path("inkColor").asText();
        }
        JsonNode required = bindings.parse(requirements);
        if (required.isObject()) {
            JsonNode supplied = required.path("styles");
            if (supplied.isArray()) for (JsonNode override : supplied) {
                require(override.path("styleId").asLong() == styleId, "工序色号覆盖不属于所选菲林样式");
                if (!override.has("inkColor")) continue;
                require(override.path("inkColor").isTextual() && override.path("inkColor").asText().length() <= 100,
                        "样式色号须为100字以内文本");
                ink = override.path("inkColor").asText();
            }
        }
        style.put("inkColor", ink);
        return result;
    }

    /** 严格读取独立样式快照；不查询当前样式，兼容历史快照。 */
    public ObjectNode frozen(String raw) {
        JsonNode snapshot = bindings.parse(raw);
        require(snapshot != null && snapshot.isObject() && "STYLE".equals(snapshot.path("model").asText()),
                "菲林样式快照缺失或身份不一致");
        JsonNode styles = snapshot.path("styles");
        require(styles.isArray() && styles.size() == 1, "菲林样式快照必须且只能记录一个样式");
        JsonNode style = styles.get(0);
        require(style.path("styleId").isIntegralNumber() && style.path("styleId").asLong() > 0
                        && style.path("styleNo").isTextual() && !style.path("styleNo").asText().isBlank()
                        && style.path("inkColor").isTextual(),
                "菲林样式快照样式身份/色号缺失或重复");
        return ((ObjectNode) snapshot).deepCopy();
    }
}
