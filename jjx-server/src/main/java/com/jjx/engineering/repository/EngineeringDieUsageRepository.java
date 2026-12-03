package com.jjx.engineering.repository;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 刀模使用写模型：始终先锁刀模聚合根，再读取/锁定使用记录；不修改刀模状态。 */
@Repository
@RequiredArgsConstructor
public class EngineeringDieUsageRepository {
    /** 所有在借查询共用：在借状态且尚未登记归还时间；不持久化第二份在借标记。 */
    public static final String UNRETURNED = "status=? AND return_time IS NULL";
    private final JdbcTemplate jdbc;

    public record Die(long id, String dieNo, String name, String purpose, String specification,
                      String version, String location, DieStatus status, Integer quantity) {}
    public record Usage(long id, long dieId, String borrower, LocalDate dueDate, int quantity,
                        String orderNo, String remark, DieUsageStatus status, LocalDateTime returnedAt) {
        public boolean unreturned() { return status == DieUsageStatus.BORROWED && returnedAt == null; }
    }

    public Die lockDie(long dieId) {
        var rows = jdbc.query("""
                SELECT die_id,die_no,die_name,purpose,specification,version,location,status,quantity
                FROM engineering_die WHERE die_id=? AND del_flag='0' FOR UPDATE
                """, (rs, n) -> new Die(rs.getLong("die_id"), rs.getString("die_no"), rs.getString("die_name"),
                rs.getString("purpose"), rs.getString("specification"), rs.getString("version"), rs.getString("location"),
                DieStatus.valueOf(rs.getString("status")), rs.getObject("quantity", Integer.class)), dieId);
        if (rows.isEmpty()) throw new BusinessException("刀模不存在：" + dieId);
        return rows.getFirst();
    }

    public List<Usage> unreturned(long dieId) {
        // 锁定读取得当前已提交状态；维护与借还共用父行锁，避免RR事务读到旧借用快照。
        return jdbc.query("SELECT usage_id,die_id,borrower,due_date,quantity,order_no,remark,status,return_time "
                + "FROM engineering_die_usage WHERE die_id=? AND " + UNRETURNED + " ORDER BY usage_id FOR UPDATE",
                (rs, n) -> usage(rs), dieId, DieUsageStatus.BORROWED.name());
    }

    public Usage findUsage(long usageId, boolean lock) {
        var rows = jdbc.query("SELECT usage_id,die_id,borrower,due_date,quantity,order_no,remark,status,return_time "
                + "FROM engineering_die_usage WHERE usage_id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, n) -> usage(rs), usageId);
        if (rows.isEmpty()) throw new BusinessException("该领用记录不存在或已归还");
        return rows.getFirst();
    }

    private Usage usage(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Usage(rs.getLong("usage_id"), rs.getLong("die_id"), rs.getString("borrower"),
                rs.getObject("due_date", LocalDate.class), rs.getInt("quantity"), rs.getString("order_no"),
                rs.getString("remark"), DieUsageStatus.valueOf(rs.getString("status")), rs.getObject("return_time", LocalDateTime.class));
    }

    public long borrow(long dieId, String borrower, int quantity, LocalDate due, String orderNo, String remark, String operator) {
        var key = new GeneratedKeyHolder();
        jdbc.update(c -> {
            var ps = c.prepareStatement("INSERT INTO engineering_die_usage(die_id,borrower,borrow_time,due_date,quantity,order_no,remark,status,create_by) "
                    + "VALUES(?,?,NOW(),?,?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, dieId); ps.setString(2, borrower); ps.setObject(3, due);
            ps.setInt(4, quantity); ps.setString(5, orderNo); ps.setString(6, remark);
            ps.setString(7, DieUsageStatus.BORROWED.name()); ps.setString(8, operator);
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    public boolean returnUsage(long usageId, String operator) {
        return jdbc.update("UPDATE engineering_die_usage SET status=?,return_time=NOW(),returner=?,update_by=? "
                        + "WHERE usage_id=? AND " + UNRETURNED,
                DieUsageStatus.RETURNED.name(), operator, operator, usageId, DieUsageStatus.BORROWED.name()) == 1;
    }
}
