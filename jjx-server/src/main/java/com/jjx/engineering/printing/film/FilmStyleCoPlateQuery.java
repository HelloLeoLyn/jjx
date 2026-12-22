package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 色版行手动共版读取（dev-20261222-010）。
 * 只按用户保存的 co_plate_group_id 做组内展开，不比较图案、颜色、产品、版本或资源状态。
 */
@Repository
@RequiredArgsConstructor
public class FilmStyleCoPlateQuery {
    private final JdbcTemplate jdbc;

    /**
     * 共版组有效期：未设共版的色版视作单成员组，避免调用方为“无共版”另写分支。
     * groupId 为 null 表示该行尚未设置共版。
     */
    public record Group(Long groupId, Set<Long> styleIds, String label) {}

    /** 每个入参色版 → 该色版所属共版组的全部色版ID；无共版时只含自身。 */
    public Map<Long, Set<Long>> members(Collection<Long> styleIds) {
        Map<Long, Set<Long>> result = new LinkedHashMap<>();
        List<Long> ids = ids(styleIds);
        if (ids.isEmpty()) return result;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT style_id AS styleId, co_plate_group_id AS groupId FROM style WHERE style_id IN ("
                        + FilmQuery.marks(ids.size()) + ")",
                ids.toArray());
        Map<Long, Long> groupOf = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            groupOf.put(number(row.get("styleId")), numberOrNull(row.get("groupId")));
        }
        Map<Long, Set<Long>> byGroup = new LinkedHashMap<>();
        List<Long> groups = new ArrayList<>(new LinkedHashSet<>(groupOf.values().stream()
                .filter(Objects::nonNull).toList()));
        if (!groups.isEmpty()) {
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT style_id AS styleId, co_plate_group_id AS groupId FROM style WHERE co_plate_group_id IN ("
                            + FilmQuery.marks(groups.size()) + ")",
                    groups.toArray())) {
                Set<Long> members = byGroup.computeIfAbsent(numberOrNull(row.get("groupId")), key -> new LinkedHashSet<>());
                members.add(number(row.get("styleId")));
            }
        }
        for (Long id : ids) {
            Long groupId = groupOf.get(id);
            Set<Long> members = new LinkedHashSet<>();
            members.add(id);
            if (groupId != null) members.addAll(byGroup.getOrDefault(groupId, Set.of()));
            result.put(id, members);
        }
        return result;
    }

    /** 入参色版及其同组色版的并集；无共版时返回自身。 */
    public Set<Long> expand(Collection<Long> styleIds) {
        Set<Long> result = new LinkedHashSet<>();
        for (Set<Long> members : members(styleIds).values()) result.addAll(members);
        return result;
    }

    /** 组信息与展示用色版号；仅用于界面提示，不参与任何业务校验。 */
    public Map<Long, Group> groups(Collection<Long> styleIds) {
        Map<Long, Group> result = new LinkedHashMap<>();
        Map<Long, Set<Long>> memberMap = members(styleIds);
        if (memberMap.isEmpty()) return result;
        List<Long> ids = ids(styleIds);
        Map<Long, Long> groupOf = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT style_id AS styleId, co_plate_group_id AS groupId FROM style WHERE style_id IN ("
                        + FilmQuery.marks(ids.size()) + ")",
                ids.toArray())) {
            groupOf.put(number(row.get("styleId")), numberOrNull(row.get("groupId")));
        }
        Set<Long> allMembers = new LinkedHashSet<>();
        memberMap.values().forEach(allMembers::addAll);
        Map<Long, String> styleNos = new LinkedHashMap<>();
        if (!allMembers.isEmpty()) {
            List<Long> memberIds = new ArrayList<>(allMembers);
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT style_id AS styleId, style_no AS styleNo FROM style WHERE style_id IN ("
                            + FilmQuery.marks(memberIds.size()) + ") ORDER BY style_no, style_id",
                    memberIds.toArray())) {
                styleNos.put(number(row.get("styleId")), Objects.toString(row.get("styleNo"), ""));
            }
        }
        for (Long id : ids) {
            Set<Long> members = memberMap.getOrDefault(id, new LinkedHashSet<>(Set.of(id)));
            TreeSet<String> labels = new TreeSet<>();
            for (Long member : members) {
                String no = styleNos.get(member);
                if (no != null && !no.isBlank()) labels.add(no);
            }
            result.put(id, new Group(groupOf.get(id), members, String.join("、", labels)));
        }
        return result;
    }

    /** 展示用身份：色版按主键 IN，产品跨聚合单表 IN 后组装，不存展示字段。 */
    public Map<Long, Map<String, Object>> identities(Collection<Long> styleIds) {
        List<Long> ids = ids(styleIds);
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        if (ids.isEmpty()) return result;
        var rows = jdbc.queryForList("SELECT style_id AS styleId,style_no AS styleNo,name,product_id AS productId"
                + " FROM style WHERE style_id IN (" + FilmQuery.marks(ids.size()) + ") ORDER BY style_no,style_id",
                ids.toArray());
        List<Long> productIds = rows.stream().map(row -> numberOrNull(row.get("productId")))
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Map<String, Object>> products = new LinkedHashMap<>();
        if (!productIds.isEmpty()) {
            for (var product : jdbc.queryForList("SELECT product_id AS productId,product_code AS productCode,"
                    + "product_name AS productName FROM product WHERE product_id IN ("
                    + FilmQuery.marks(productIds.size()) + ")", productIds.toArray()))
                products.put(number(product.get("productId")), product);
        }
        for (var row : rows) {
            var product = products.get(number(row.get("productId")));
            row.put("productCode", product == null ? null : product.get("productCode"));
            row.put("productName", product == null ? null : product.get("productName"));
            result.put(number(row.get("styleId")), row);
        }
        return result;
    }

    private static List<Long> ids(Collection<Long> styleIds) {
        if (styleIds == null) return List.of();
        return styleIds.stream().filter(Objects::nonNull).filter(id -> id > 0).distinct().toList();
    }

    private static long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private static Long numberOrNull(Object value) {
        return value instanceof Number number && number.longValue() > 0 ? number.longValue() : null;
    }
}
