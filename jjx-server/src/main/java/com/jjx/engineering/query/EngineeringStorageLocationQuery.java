package com.jjx.engineering.query;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 读模型：网框/刀模的最近使用存放位置（任务码 dev-20261212-008）。
 *
 * <p>存放位置仍是自由文本，不建库位主数据；这里只给前端下拉的候选，单表查询、无 JOIN。
 * 按最近一次更新倒序（同刻按主键倒序），trim 后忽略大小写（表 collation 为
 * utf8mb4_unicode_ci）去重，最多 20 条，由前端再截 10 条。</p>
 */
@Repository
@RequiredArgsConstructor
public class EngineeringStorageLocationQuery {
    private final JdbcTemplate jdbc;

    /** 网框最近使用的存放位置。 */
    public List<String> recentScreenFrameLocations(int limit) {
        return jdbc.queryForList(
                "SELECT TRIM(location) FROM engineering_screen_frame"
                        + " WHERE del_flag='0' AND location IS NOT NULL AND TRIM(location)<>''"
                        + " GROUP BY TRIM(location)"
                        + " ORDER BY MAX(update_time) DESC, MAX(frame_id) DESC LIMIT ?",
                String.class, cap(limit));
    }

    /** 刀模最近使用的存放位置。 */
    public List<String> recentDieLocations(int limit) {
        return jdbc.queryForList(
                "SELECT TRIM(location) FROM engineering_die"
                        + " WHERE del_flag='0' AND location IS NOT NULL AND TRIM(location)<>''"
                        + " GROUP BY TRIM(location)"
                        + " ORDER BY MAX(update_time) DESC, MAX(die_id) DESC LIMIT ?",
                String.class, cap(limit));
    }

    private static int cap(int limit) {
        return Math.max(1, Math.min(20, limit));
    }
}
