package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class FilmStyleDisableImpactProvider implements DisableImpactProvider {
    private final FilmQuery query;
    private final FilmStyleImpactRepository repository;

    public String type() {
        return "FILM";
    }

    public String label() {
        return "档案";
    }

    public List<Map<String, Object>> preview(DisableImpactCoordinator.Source source) {
        var result = new ArrayList<Map<String, Object>>();
        for (var row : query.filmsOfStyle(source.id())) {
            var item = new LinkedHashMap<>(row);
            boolean only = ((Number) row.get("styleCount")).intValue() == 1;
            item.put("id", row.get("filmId"));
            item.put("no", row.get("filmNo"));
            item.put("styleId", source.id());
            item.put("editable", true);
            item.put("onlyThisStyle", only);
            item.put("allowedActions", only ? List.of("REBIND") : List.of("KEEP", "REBIND"));
            item.put("recommended", only ? "REBIND" : "KEEP");
            result.add(item);
        }
        return result;
    }

    public void lock(DisableImpactCoordinator.Source source, List<Map<String, Object>> rows) {
        repository.lock(rows.stream().map(r -> ((Number) r.get("id")).longValue()).toList());
    }

    public void validate(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item) {
        if (!"REBIND".equals(item.action())) return;
        var target = query.style(item.rebindStyleId());
        StyleDisableImpactService.validateTarget(source, target);
        if (query.styleLinked(item.id(), item.rebindStyleId()))
            throw new BusinessException("档案已关联该目标样式");
    }

    public Map<String, Object> apply(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item,
            String user) {
        var after = new LinkedHashMap<>(row);
        if ("REBIND".equals(item.action())) {
            repository.rebind(item.id(), source.id(), item.rebindStyleId(), user);
            after.put("oldStyleId", source.id());
            after.put("newStyleId", item.rebindStyleId());
            after.put("styleId", item.rebindStyleId());
        }
        return after;
    }
}
