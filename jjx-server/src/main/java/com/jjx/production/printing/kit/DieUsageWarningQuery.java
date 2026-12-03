package com.jjx.production.printing.kit;

import com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.ResourceType;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 读模型：产品关联单表过滤后，跨聚合批量IN读取刀模与使用记录，无JOIN和逐刀查询。
 * 索引：idx_resource_product_product(product_id,resource_type)、刀模主键、idx_engineering_die_usage_die_status(die_id,status)。 */
@Repository
@RequiredArgsConstructor
public class DieUsageWarningQuery {
    private final JdbcTemplate jdbc;
    public record Borrowed(String borrower, LocalDate dueDate) {}
    public record WarningSource(String dieNo, String status, List<Borrowed> borrowed) {}

    public List<WarningSource> byProduct(long productId) {
        var ids = jdbc.queryForList("SELECT resource_id FROM engineering_resource_product_rel WHERE product_id=? AND resource_type=? AND is_active=1",
                Long.class, productId, ResourceType.DIE.name()).stream().distinct().toList();
        if (ids.isEmpty()) return List.of();
        var dies = jdbc.queryForList("SELECT die_id,die_no,status FROM engineering_die WHERE del_flag='0' AND die_id IN (" + marks(ids.size()) + ") ORDER BY die_no", ids.toArray());
        if (dies.isEmpty()) return List.of();
        var dieIds = dies.stream().map(row -> ((Number) row.get("die_id")).longValue()).toList();
        var args = new java.util.ArrayList<Object>(dieIds); args.add(DieUsageStatus.BORROWED.name());
        var usages = jdbc.queryForList("SELECT die_id,borrower,due_date FROM engineering_die_usage WHERE die_id IN (" + marks(dieIds.size()) + ") AND "
                + EngineeringDieUsageRepository.UNRETURNED + " ORDER BY usage_id", args.toArray());
        Map<Long, List<Map<String, Object>>> byDie = usages.stream().collect(Collectors.groupingBy(row -> ((Number) row.get("die_id")).longValue()));
        return dies.stream().map(row -> new WarningSource(String.valueOf(row.get("die_no")), String.valueOf(row.get("status")),
                byDie.getOrDefault(((Number) row.get("die_id")).longValue(), List.of()).stream()
                        .map(usage -> new Borrowed(String.valueOf(usage.get("borrower")), usage.get("due_date") == null ? null : LocalDate.parse(usage.get("due_date").toString()))).toList())).toList();
    }

    private String marks(int count) { return "?" + ",?".repeat(count - 1); }
}
