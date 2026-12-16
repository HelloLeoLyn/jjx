package com.jjx.engineering.query;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 读模型：网框/刀模的存放位置（任务码 dev-20261212-008），以及刀模库位标准位校验/选择所需只读数据
 * （dev-20261215-022）。
 *
 * <p>单表查询、无 JOIN；最近使用位置按最近一次更新倒序（同刻按主键倒序），trim 后忽略大小写
 * （表 collation 为 utf8mb4_unicode_ci）去重，最多 20 条，由前端再截 10 条。</p>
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

    /** 刀模最近使用的存放位置（仅历史旧文本；新刀模位置改用 location_id/slot_no）。 */
    public List<String> recentDieLocations(int limit) {
        return jdbc.queryForList(
                "SELECT TRIM(location) FROM engineering_die"
                        + " WHERE del_flag='0' AND location IS NOT NULL AND TRIM(location)<>''"
                        + " GROUP BY TRIM(location)"
                        + " ORDER BY MAX(update_time) DESC, MAX(die_id) DESC LIMIT ?",
                String.class, cap(limit));
    }

    /** 刀模仓 WH-DIE 的仓库ID；刀模库位选择与校验共用。 */
    public Long dieWarehouseId() {
        List<Long> ids = jdbc.queryForList(
                "SELECT warehouse_id FROM inventory_warehouse WHERE warehouse_code='WH-DIE' LIMIT 1",
                Long.class);
        if (ids.isEmpty()) throw new BusinessException("刀模仓 WH-DIE 不存在");
        return ids.get(0);
    }

    /** 菲林仓 WH-FLM 的仓库ID；菲林库位选择与校验共用（dev-20261216-031）。 */
    public Long filmWarehouseId() {
        List<Long> ids = jdbc.queryForList(
                "SELECT warehouse_id FROM inventory_warehouse WHERE warehouse_code='WH-FLM' LIMIT 1",
                Long.class);
        if (ids.isEmpty()) throw new BusinessException("菲林仓 WH-FLM 不存在");
        return ids.get(0);
    }

    /** 库位引用（单表只读）。 */
    public record LocationRef(Long locationId, Long warehouseId, Long parentId,
                              String locationCode, String locationName, String status) {
    }

    /** 按主键取单个库位；用于刀模位置校验逐级回溯上级状态。 */
    public LocationRef location(Long locationId) {
        if (locationId == null) return null;
        List<LocationRef> rows = jdbc.query(
                "SELECT location_id,warehouse_id,parent_id,location_code,location_name,status"
                        + " FROM inventory_storage_location WHERE location_id=?",
                (rs, rowNum) -> row(rs), locationId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 刀模导入：按标准名称或标准编码定位 WH-DIE 的库位（单表查询）。 */
    public LocationRef dieLocationByText(Long warehouseId, String text) {
        List<LocationRef> rows = jdbc.query(
                "SELECT location_id,warehouse_id,parent_id,location_code,location_name,status"
                        + " FROM inventory_storage_location WHERE warehouse_id=?"
                        + " AND (location_name=? OR location_code=?) ORDER BY location_id LIMIT 1",
                (rs, rowNum) -> row(rs), warehouseId, text, text);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 直接下级数量；为 0 才是末级位。 */
    public int childrenCount(Long locationId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inventory_storage_location WHERE parent_id=?",
                Integer.class, locationId);
        return count == null ? 0 : count;
    }

    /** 刀模库位选择器：只返 WH-DIE 启用且末级的格，按名称/编码模糊匹配，默认 50 条。 */
    public List<LocationRef> dieLeaves(String keyword, Integer limit) {
        return leaves(dieWarehouseId(), keyword, limit);
    }

    /** 菲林库位选择器：只返 WH-FLM 启用且末级的格，按名称/编码模糊匹配，默认 50 条（dev-20261216-031）。 */
    public List<LocationRef> filmLeaves(String keyword, Integer limit) {
        return leaves(filmWarehouseId(), keyword, limit);
    }

    private List<LocationRef> leaves(Long warehouseId, String keyword, Integer limit) {
        int size = limit == null ? 50 : Math.max(1, Math.min(limit, 200));
        String text = keyword == null ? null : keyword.trim();
        String needle = text == null || text.isEmpty() ? null : text.toLowerCase(Locale.ROOT);
        List<LocationRef> rows = jdbc.query(
                "SELECT location_id,warehouse_id,parent_id,location_code,location_name,status"
                        + " FROM inventory_storage_location WHERE warehouse_id=?"
                        + " ORDER BY sort_order,location_id",
                (rs, rowNum) -> row(rs), warehouseId);
        Map<Long, LocationRef> index = new LinkedHashMap<>();
        Set<Long> parentIds = new HashSet<>();
        for (LocationRef location : rows) {
            index.put(location.locationId(), location);
            if (location.parentId() != null) parentIds.add(location.parentId());
        }
        List<LocationRef> result = new ArrayList<>();
        for (LocationRef location : rows) {
            if (!StorageLocationStatusEnum.NORMAL.getCode().equals(location.status())
                    || parentIds.contains(location.locationId()) || !enabledAncestors(location, index)) continue;
            if (needle != null) {
                String name = Objects.toString(location.locationName(), "").toLowerCase(Locale.ROOT);
                String code = Objects.toString(location.locationCode(), "").toLowerCase(Locale.ROOT);
                if (!name.contains(needle) && !code.contains(needle)) continue;
            }
            result.add(location);
            if (result.size() >= size) break;
        }
        return result;
    }

    /** 刀模库位回显：返回 WH-DIE 内的库位，不匹配返回 null。 */
    public LocationRef dieLocation(Long locationId) {
        LocationRef location = location(locationId);
        if (location == null || !Objects.equals(dieWarehouseId(), location.warehouseId())) return null;
        return location;
    }

    /** 菲林库位回显：返回 WH-FLM 内的库位，不匹配返回 null（dev-20261216-031）。 */
    public LocationRef filmLocation(Long locationId) {
        LocationRef location = location(locationId);
        if (location == null || !Objects.equals(filmWarehouseId(), location.warehouseId())) return null;
        return location;
    }

    private static boolean enabledAncestors(LocationRef location, Map<Long, LocationRef> index) {
        Set<Long> visited = new HashSet<>();
        LocationRef node = location;
        while (node != null) {
            if (!StorageLocationStatusEnum.NORMAL.getCode().equals(node.status())) return false;
            if (node.parentId() == null) return true;
            if (!visited.add(node.locationId())) return false;
            LocationRef parent = index.get(node.parentId());
            if (parent == null || !Objects.equals(parent.warehouseId(), location.warehouseId())) return false;
            node = parent;
        }
        return false;
    }

    private static LocationRef row(ResultSet rs) throws SQLException {
        return new LocationRef(
                rs.getLong("location_id"),
                rs.getObject("warehouse_id", Long.class),
                rs.getObject("parent_id", Long.class),
                rs.getString("location_code"),
                rs.getString("location_name"),
                rs.getString("status"));
    }

    private static int cap(int limit) {
        return Math.max(1, Math.min(20, limit));
    }
}
