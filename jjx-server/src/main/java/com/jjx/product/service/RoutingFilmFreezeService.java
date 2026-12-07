package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.PrintChainQuery;
import com.jjx.engineering.printing.film.FilmVersionRepository;
import com.jjx.engineering.printing.film.FilmVersionService;
import com.jjx.engineering.printing.film.FilmVersionSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 工艺路线印刷行的菲林版本冻结（任务码 dev-20261207-004）。
 * 唯一样式 → 产品主档下唯一已发布版本；多候选/无已发布版本一律明确阻断，绝不猜版本。
 * 冻结只在调用方事务内执行；审批只复核既有版本，不追最新。
 */
@Service
@RequiredArgsConstructor
public class RoutingFilmFreezeService {
    private final FilmVersionService versions;
    private final FilmVersionRepository masters;
    private final RoutingFilmVersionQuery versionQuery;
    private final com.jjx.engineering.printing.film.FilmVersionQuery filmVersions;
    private final FilmVersionSnapshot snapshots;
    private final PrintChainQuery chains;
    private final ObjectMapper json;

    /** 版本选择结果（预览与冻结共用同一推导规则）。 */
    public record Choice(long versionId, int versionNo) {}

    /** 冻结结果：版本快照是真源；styles 是兼容旧消费方的 FILM 形状绑定。 */
    public record Frozen(long versionId, int versionNo, ObjectNode version, ObjectNode styles, Long filmId) {}

    /** 预览提交将冻结的版本；不锁库、不写行。 */
    public Choice choose(long productId, long styleId) {
        requireProduct(productId);
        var master = masters.master(productId, false);
        if (master == null)
            throw new BusinessException(422, "产品尚未建立菲林主档，无法冻结菲林版本");
        var candidates = versionQuery.publishedVersionsForStyle(master.masterId(), styleId);
        if (candidates.isEmpty())
            throw new BusinessException(422, "菲林样式【" + styleLabel(styleId) + "】没有已发布菲林版本，请先发布版本后再提交");
        if (candidates.size() > 1)
            throw new BusinessException(422, "菲林样式【" + styleLabel(styleId) + "】命中 " + candidates.size()
                    + " 个已发布菲林版本，无法自动推导唯一版本，请先收敛版本");
        return choice(candidates.getFirst());
    }

    /** 提交时冻结：先锁产品主档，再选当前已发布版本；与并发发布串行。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Frozen freeze(long productId, long styleId, Long currentFilmId) {
        requireProduct(productId);
        var master = masters.master(productId, true);
        if (master == null)
            throw new BusinessException(422, "产品尚未建立菲林主档，无法冻结菲林版本");
        var candidates = versionQuery.publishedVersionsForStyle(master.masterId(), styleId);
        if (candidates.isEmpty())
            throw new BusinessException(422, "菲林样式【" + styleLabel(styleId) + "】没有已发布菲林版本，请先发布版本后再提交");
        if (candidates.size() > 1)
            throw new BusinessException(422, "菲林样式【" + styleLabel(styleId) + "】命中 " + candidates.size()
                    + " 个已发布菲林版本，无法自动推导唯一版本，请先收敛版本");
        var choice = choice(candidates.getFirst());
        var snapshot = versions.freezeVersion(productId, choice.versionId(), List.of(styleId));
        return frozen(snapshot, choice.versionId(), choice.versionNo(), styleId, currentFilmId);
    }

    /** 审批复核：只按行上已冻结的版本重取并比对，不追最新版本。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Frozen verify(long productId, long versionId, long styleId, String storedJson, Long currentFilmId) {
        requireProduct(productId);
        var fresh = versions.freezeVersion(productId, versionId, List.of(styleId));
        if (storedJson == null || storedJson.isBlank())
            throw new BusinessException(422, "路线印刷行缺少冻结的菲林版本快照，请重新提交");
        ObjectNode stored;
        try {
            stored = snapshots.parse(storedJson);
        } catch (BusinessException error) {
            throw new BusinessException(422, "路线印刷行冻结的菲林版本快照格式错误，请重新提交");
        }
        if (!snapshots.same(stored, fresh))
            throw new BusinessException(422, "路线印刷行冻结的菲林版本内容已变化，请重新提交");
        return frozen(fresh, versionId, fresh.path("versionNo").asInt(), styleId, currentFilmId);
    }

    private Choice choice(Map<String, Object> row) {
        return new Choice(((Number) row.get("versionId")).longValue(), ((Number) row.get("versionNo")).intValue());
    }

    /**
     * FILM 形状绑定供旧消费方（作业规范/出片/齐套）继续读取；版本身份另存于版本快照与路线行。
     * 档案身份优先取版本内容的设计来源，其次取行上已有档案，最后按样式的唯一启用档案推导。
     */
    private Frozen frozen(ObjectNode versionSnapshot, long versionId, int versionNo, long styleId, Long currentFilmId) {
        Long filmId = sourceFilmId(versionSnapshot);
        ObjectNode styles = json.createObjectNode().put("model", "FILM");
        Map<String, Object> film = null;
        if (filmId == null && currentFilmId != null && currentFilmId > 0) filmId = currentFilmId;
        if (filmId == null) {
            film = linkedFilm(styleId);
            if (film != null) filmId = ((Number) film.get("filmId")).longValue();
        } else if (!versionSnapshot.path("sourceFilm").isObject()) {
            long wanted = filmId;
            film = chains.filmsOfStyles(List.of(styleId)).stream()
                    .filter(row -> row.get("filmId") instanceof Number id && id.longValue() == wanted)
                    .findFirst().orElse(null);
        }
        if (filmId != null) styles.put("filmId", filmId);
        var source = versionSnapshot.path("sourceFilm");
        if (source.isObject()) {
            putText(styles, "filmNo", source.path("filmNo").asText(null));
            putText(styles, "filmName", source.path("filmName").asText(null));
            if (!source.path("designFileId").isMissingNode() && !source.path("designFileId").isNull())
                styles.set("designFileId", source.path("designFileId").deepCopy());
        } else if (film != null) {
            putText(styles, "filmNo", Objects.toString(film.get("filmNo"), null));
            putText(styles, "filmName", Objects.toString(film.get("filmName"), null));
            if (film.get("designFileId") != null) styles.set("designFileId", json.valueToTree(film.get("designFileId")));
        }
        styles.set("styles", versionSnapshot.path("styles").deepCopy());
        styles.put("versionId", versionId);
        styles.put("versionNo", versionNo);
        return new Frozen(versionId, versionNo, versionSnapshot.deepCopy(), styles, filmId);
    }

    private Long sourceFilmId(ObjectNode versionSnapshot) {
        var source = versionSnapshot.path("sourceFilm");
        if (!source.isObject()) return null;
        long filmId = source.path("filmId").asLong(0);
        return filmId > 0 ? filmId : null;
    }

    private Map<String, Object> linkedFilm(long styleId) {
        var rows = chains.filmsOfStyles(List.of(styleId)).stream()
                .filter(row -> !"DISABLED".equals(Objects.toString(row.get("filmStatus"), "")))
                .toList();
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private void putText(ObjectNode node, String key, String value) {
        if (value != null && !value.isBlank()) node.put(key, value);
    }

    private String styleLabel(long styleId) {
        try {
            var rows = filmVersions.styles(List.of(styleId));
            if (!rows.isEmpty()) return Objects.toString(rows.getFirst().get("styleNo"), "#" + styleId);
        } catch (RuntimeException ignored) {
            // 仅用于错误提示：查不到样式时退回ID，不掩盖真正的冻结异常。
        }
        return "#" + styleId;
    }

    private void requireProduct(long productId) {
        if (productId <= 0)
            throw new BusinessException(422, "物料产出路线没有产品菲林主档，不能冻结菲林版本");
    }
}
