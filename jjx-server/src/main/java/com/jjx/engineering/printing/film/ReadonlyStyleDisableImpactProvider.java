package com.jjx.engineering.printing.film;

import java.util.*;

/** 只读对象也逐项保留影响与审计；不修改实体片、网版或历史快照。 */
final class ReadonlyStyleDisableImpactProvider implements DisableImpactProvider {
    private final String type, label;
    private final FilmQuery query;

    ReadonlyStyleDisableImpactProvider(String type, String label, FilmQuery query) {
        this.type = type;
        this.label = label;
        this.query = query;
    }

    public String type() {
        return type;
    }

    public String label() {
        return label;
    }

    public int order() {
        return switch (type) {
            case "FILM_COPY" -> 20;
            case "SCREEN_PLATE" -> 30;
            default -> 40;
        };
    }

    public List<Map<String, Object>> preview(DisableImpactCoordinator.Source source) {
        var rows =
                switch (type) {
                    case "FILM_COPY" -> query.copiesOfStyle(source.id());
                    case "SCREEN_PLATE" -> query.plateImpacts(source.no(), source.id());
                    case "SPEC_VERSION" -> query.specItemsReferencing(source.no(), source.id());
                    default -> throw new IllegalArgumentException(type);
                };
        var result = new ArrayList<Map<String, Object>>();
        Set<Long> seen = new HashSet<>();
        for (var row : rows) {
            if ("SPEC_VERSION".equals(type)
                    && !StyleDisableImpactService.references(
                            StyleDisableImpactService.parse(row.get("snapshotJson")),
                            source.id(),
                            source.no())) continue;
            if ("SCREEN_PLATE".equals(type)
                    && !StyleDisableImpactService.references(
                            StyleDisableImpactService.parse(row.get("sourcesJson")),
                            source.id(),
                            source.no())) continue;
            String idKey =
                    switch (type) {
                        case "FILM_COPY" -> "copyId";
                        case "SCREEN_PLATE" -> "plateId";
                        default -> "versionId";
                    };
            long id = ((Number) row.get(idKey)).longValue();
            if (!seen.add(id)) continue;
            var item = new LinkedHashMap<>(row);
            item.remove("snapshotJson");
            item.remove("sourcesJson");
            item.put("id", id);
            item.put(
                    "no",
                    row.get(
                            switch (type) {
                                case "FILM_COPY" -> "copyNo";
                                case "SCREEN_PLATE" -> "plateNo";
                                default -> "versionNo";
                            }));
            item.put("editable", false);
            item.put("allowedActions", List.of("KEEP"));
            item.put("recommended", "KEEP");
            item.put(
                    "detail",
                    "SPEC_VERSION".equals(type) ? "引用停用样式后历史保留；如需替换请新建规范版本" : "历史绑定只读保留，可继续追溯");
            result.add(item);
        }
        return result;
    }
}
