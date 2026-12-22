package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 色版行手工共版维护（任务码 dev-20261222-010）。
 * 只记录操作员选择的共版关系，不比较图案、颜色、产品、版本或资源状态。
 */
@Service
@RequiredArgsConstructor
public class FilmStyleCoPlateService {
    private final JdbcTemplate jdbc;
    private final FilmStyleCoPlateQuery groups;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> set(long styleId, FilmCommands.CoPlate command) {
        if (styleId <= 0) throw new BusinessException(422, "色版ID无效");
        String user = SecurityUtils.getUsername();
        Map<String, Object> source = row(styleId, true);
        if (source == null) throw new BusinessException(404, "色版不存在，请刷新列表");
        Long oldGroup = numberOrNull(source.get("groupId"));
        Long targetId = command == null ? null : command.targetStyleId();
        if (targetId == null) {
            jdbc.update("UPDATE style SET co_plate_group_id=NULL,update_by=?,update_time=NOW(3) WHERE style_id=?",
                    user, styleId);
            cleanupSingleton(oldGroup, user);
            return result(styleId);
        }
        if (targetId <= 0) throw new BusinessException(422, "共版色版ID无效");
        if (targetId == styleId) throw new BusinessException(422, "不能与本条色版自己共版");
        Map<String, Object> target = row(targetId, true);
        if (target == null) throw new BusinessException(422, "所选共版色版不存在");
        long groupId = numberOrNull(target.get("groupId")) == null
                ? targetId : numberOrNull(target.get("groupId"));
        if (numberOrNull(target.get("groupId")) == null) {
            jdbc.update("UPDATE style SET co_plate_group_id=?,update_by=?,update_time=NOW(3) WHERE style_id=?",
                    groupId, user, targetId);
        }
        jdbc.update("UPDATE style SET co_plate_group_id=?,update_by=?,update_time=NOW(3) WHERE style_id=?",
                groupId, user, styleId);
        if (oldGroup != null && oldGroup != groupId) cleanupSingleton(oldGroup, user);
        return result(styleId);
    }

    /**
     * 保存时应用待定共版（dev-20261222-022）：本行选择的是已有色版还是同次提交的其他色版行；
     * 同次提交行下标按提交顺序解析成最终色版ID。目标校验与分组规则沿用 set。
     */
    public static Long resolvePendingTarget(int sourceIndex, Long coPlateStyleId, Integer coPlateRowIndex,
                                            List<Long> styleIds) {
        if (coPlateStyleId != null && coPlateRowIndex != null)
            throw new BusinessException(422, "共版目标只能选一种");
        if (coPlateRowIndex != null) {
            if (coPlateRowIndex < 0 || coPlateRowIndex >= styleIds.size())
                throw new BusinessException(422, "共版目标色版行无效，请重新选择");
            if (coPlateRowIndex == sourceIndex)
                throw new BusinessException(422, "不能与本条色版自己共版");
            return styleIds.get(coPlateRowIndex);
        }
        if (coPlateStyleId != null) {
            if (coPlateStyleId <= 0) throw new BusinessException(422, "共版色版ID无效");
            return coPlateStyleId;
        }
        return null;
    }

    /** 本次提交中带共版目标的色版行逐条写入共版组；与建行同一事务，失败整单回滚。 */
    @Transactional(rollbackFor = Exception.class)
    public void applyPending(List<Long> styleIds, List<Long> targets) {
        for (int index = 0; index < styleIds.size(); index += 1) {
            Long target = index < targets.size() ? targets.get(index) : null;
            if (target != null) set(styleIds.get(index), new FilmCommands.CoPlate(target));
        }
    }

    private Map<String, Object> row(long styleId, boolean lock) {
        var rows = jdbc.queryForList("SELECT style_id AS styleId,co_plate_group_id AS groupId FROM style WHERE style_id=?"
                + (lock ? " FOR UPDATE" : ""), styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 共版组只剩一条时撤销组号，避免界面把单条色版仍显示为已共版。 */
    private void cleanupSingleton(Long groupId, String user) {
        if (groupId == null) return;
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM style WHERE co_plate_group_id=?", Long.class, groupId);
        if (count == null || count > 1) return;
        jdbc.update("UPDATE style SET co_plate_group_id=NULL,update_by=?,update_time=NOW(3) WHERE co_plate_group_id=?",
                user, groupId);
    }

    private Map<String, Object> result(long styleId) {
        FilmStyleCoPlateQuery.Group group = groups.groups(List.of(styleId)).get(styleId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("styleId", styleId);
        result.put("coPlateGroupId", group == null ? null : group.groupId());
        result.put("coPlateLabel", group == null ? null : group.label());
        result.put("memberStyleIds", group == null ? List.of() : new ArrayList<>(group.styleIds()));
        return result;
    }

    private static Long numberOrNull(Object value) {
        return value instanceof Number n && n.longValue() > 0 ? n.longValue() : null;
    }
}
