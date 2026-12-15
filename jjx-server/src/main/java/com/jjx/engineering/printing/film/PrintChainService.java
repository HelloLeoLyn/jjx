package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 印刷链选择器读服务（任务码 dev-20261203-020）：一行 = 网版/菲林/样式整条链。
 * 分页以样式为单位；同一样式有多块版或多张档案时在页内展开为多行，不在 SQL 里放大行数。
 */
@Service
@RequiredArgsConstructor
public class PrintChainService {
    private static final Set<String> DEAD_PLATE = Set.of("WASHED", "SCRAPPED");
    private final PrintChainQuery chains;
    private final FilmEngineeringQuery engineering;

    public Map<String, Object> page(Long productId, String keyword, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        List<Long> plateHits = chains.styleIdsByPlateKeyword(keyword);
        List<Map<String, Object>> styles = chains.stylePage(productId, keyword, plateHits, size, (page - 1) * size);
        long total = chains.styleCount(productId, keyword, plateHits);
        List<Map<String, Object>> records = new ArrayList<>();
        if (!styles.isEmpty()) {
            List<Long> styleIds = styles.stream().map(row -> ((Number) row.get("styleId")).longValue()).toList();
            Map<Long, List<Map<String, Object>>> films = group(chains.filmsOfStyles(styleIds), "styleId");
            Map<Long, List<Map<String, Object>>> plates = group(chains.platesOfStyles(styleIds), "styleId");
            List<Long> frameIds = new ArrayList<>(), stretchIds = new ArrayList<>();
            for (var list : plates.values())
                for (var plate : list) {
                    if (plate.get("frameId") != null) frameIds.add(((Number) plate.get("frameId")).longValue());
                    if (plate.get("stretchId") != null) stretchIds.add(((Number) plate.get("stretchId")).longValue());
                }
            Map<Long, Map<String, Object>> frames = index(engineering.frames(frameIds), "frameId");
            Map<Long, Map<String, Object>> stretches = index(engineering.stretches(stretchIds), "stretchId");
            for (var style : styles) {
                long styleId = ((Number) style.get("styleId")).longValue();
                var styleFilms = films.getOrDefault(styleId, List.of());
                var stylePlates = plates.getOrDefault(styleId, List.of()).stream()
                        .filter(plate -> !DEAD_PLATE.contains(Objects.toString(plate.get("status"), ""))).toList();
                if (stylePlates.isEmpty()) {
                    if (styleFilms.isEmpty()) records.add(row(style, null, null, null));
                    else for (var film : styleFilms) records.add(row(style, film, null, null));
                    continue;
                }
                for (var plate : stylePlates) {
                    var film = matchFilm(styleFilms, plate.get("filmId"));
                    boolean usable = usable(plate, frames, stretches);
                    Map<String, Object> state = Map.of("plateStatus", Objects.toString(plate.get("status"), ""),
                            "plateUsable", usable);
                    records.add(row(style, film, plate, state));
                }
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", total);
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    private Map<String, Object> row(Map<String, Object> style, Map<String, Object> film, Map<String, Object> plate,
                                    Map<String, Object> state) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("styleId", style.get("styleId"));
        row.put("styleNo", style.get("styleNo"));
        row.put("name", style.get("name"));
        row.put("colorNo", style.get("colorNo"));
        row.put("inkNo", style.get("inkNo"));
        row.put("printSide", style.get("printSide"));
        row.put("printOptions", style.get("printOptions"));
        row.put("finish", style.get("finish"));
        row.put("mesh", style.get("mesh"));
        row.put("status", style.get("status"));
        row.put("filmId", film == null ? null : film.get("filmId"));
        row.put("filmNo", film == null ? null : film.get("filmNo"));
        row.put("filmName", film == null ? null : film.get("filmName"));
        row.put("designFileId", film == null ? null : film.get("designFileId"));
        row.put("filmStatus", film == null ? null : film.get("filmStatus"));
        row.put("plateId", plate == null ? null : plate.get("plateId"));
        row.put("plateNo", plate == null ? null : plate.get("plateNo"));
        row.put("plateStatus", state == null ? null : state.get("plateStatus"));
        row.put("platePosition", plate == null ? null : plate.get("position"));
        row.put("plateUsable", state == null ? null : state.get("plateUsable"));
        return row;
    }

    private Map<String, Object> matchFilm(List<Map<String, Object>> films, Object filmId) {
        if (films.isEmpty()) return null;
        if (filmId != null) {
            long id = ((Number) filmId).longValue();
            for (var film : films) if (((Number) film.get("filmId")).longValue() == id) return film;
        }
        return films.getFirst();
    }

    /** 与 FilmPlateService 候选口径一致：版已放行、框可用、绷网当前合格。 */
    private boolean usable(Map<String, Object> plate, Map<Long, Map<String, Object>> frames, Map<Long, Map<String, Object>> stretches) {
        if (!"RELEASED".equals(Objects.toString(plate.get("status"), ""))) return false;
        var frame = plate.get("frameId") == null ? null : frames.get(((Number) plate.get("frameId")).longValue());
        if (frame == null || !"READY".equals(Objects.toString(frame.get("status"), ""))
                || !"0".equals(Objects.toString(frame.get("delFlag"), "0"))) return false;
        var stretch = plate.get("stretchId") == null ? null : stretches.get(((Number) plate.get("stretchId")).longValue());
        if (stretch == null || stretch.get("endTime") != null) return false;
        Object qualified = stretch.get("qualified");
        return Boolean.TRUE.equals(qualified) || Integer.valueOf(1).equals(qualified);
    }

    private Map<Long, List<Map<String, Object>>> group(List<Map<String, Object>> rows, String key) {
        Map<Long, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (var row : rows) {
            Object value = row.get(key);
            if (value == null) continue;
            grouped.computeIfAbsent(((Number) value).longValue(), id -> new ArrayList<>()).add(row);
        }
        return grouped;
    }

    private Map<Long, Map<String, Object>> index(List<Map<String, Object>> rows, String key) {
        Map<Long, Map<String, Object>> indexed = new HashMap<>();
        for (var row : rows) {
            Object value = row.get(key);
            if (value != null) indexed.put(((Number) value).longValue(), row);
        }
        return indexed;
    }
}
