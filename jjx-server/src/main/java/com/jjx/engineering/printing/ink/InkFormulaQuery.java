package com.jjx.engineering.printing.ink;

import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 油墨标准配方读模型（dev-20261216-018）。
 * 单表/聚合内 JOIN 查询：列表按 (color_no,status,update_time) 索引取数，明细按 (formula_id,sort_order) 索引取数；
 * 跨聚合的原料校验由调用方用单表 IN 批量查询，不在本类做跨聚合 JOIN。
 */
@Repository
@RequiredArgsConstructor
public class InkFormulaQuery {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String HEADER = "SELECT f.formula_id AS formulaId,f.color_no AS colorNo,f.name AS name,f.status AS status,"
            + "f.remark AS remark,f.create_by AS createBy,f.update_by AS updateBy,f.create_time AS createTime,"
            + "f.update_time AS updateTime FROM ink_formula f";
    private final JdbcTemplate jdbc;

    public Map<String, Object> list(String keyword, String colorNo, Integer status, int page, int size) {
        var args = new ArrayList<Object>();
        String where = " WHERE 1=1";
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (f.color_no LIKE ? OR f.name LIKE ?)";
            args.add("%" + keyword.trim() + "%");
            args.add("%" + keyword.trim() + "%");
        }
        if (colorNo != null && !colorNo.isBlank()) {
            where += " AND f.color_no=?";
            args.add(InkBatchService.color(colorNo));
        }
        if (status != null) {
            where += " AND f.status=?";
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM ink_formula f" + where, Long.class, args.toArray());
        args.add(size);
        args.add((page - 1) * size);
        List<Map<String, Object>> records = jdbc.query(
                "SELECT f.formula_id AS formulaId,f.color_no AS colorNo,f.name AS name,f.status AS status,"
                        + "f.remark AS remark,f.create_by AS createBy,f.update_by AS updateBy,f.create_time AS createTime,"
                        + "f.update_time AS updateTime,COUNT(l.line_id) AS lineCount,COALESCE(SUM(l.grams),0) AS totalGrams "
                        + "FROM ink_formula f LEFT JOIN ink_formula_line l ON l.formula_id=f.formula_id"
                        + where + " GROUP BY f.formula_id ORDER BY f.update_time DESC,f.formula_id DESC LIMIT ? OFFSET ?",
                (rs, n) -> {
                    Map<String, Object> row = header(rs);
                    row.put("lineCount", rs.getLong("lineCount"));
                    row.put("totalGrams", rs.getBigDecimal("totalGrams"));
                    return row;
                }, args.toArray());
        return Map.of("records", records, "total", total == null ? 0 : total);
    }

    public Map<String, Object> detail(long formulaId) {
        List<Map<String, Object>> rows = jdbc.query(HEADER + " WHERE f.formula_id=?", (rs, n) -> header(rs), formulaId);
        if (rows.isEmpty()) throw new BusinessException(404, "配方不存在");
        var formula = rows.getFirst();
        var lines = lines(formulaId);
        formula.put("lines", lines);
        formula.put("lineCount", lines.size());
        formula.put("totalGrams", total(lines));
        return formula;
    }

    /**
     * 按色号取启用配方：有多条启用时返回最近更新（update_time 倒序、formula_id 倒序）的一条，
     * 并用 selection=LATEST / enabledCount / message 说明；没有启用配方时 formula=null 并区分「无配方」与「均已停用」。
     */
    public Map<String, Object> enabled(String colorNo) {
        String color = InkBatchService.color(colorNo);
        if (color.isEmpty()) throw new BusinessException("请选择色号");
        var enabledIds = jdbc.queryForList(
                "SELECT formula_id FROM ink_formula WHERE color_no=? AND status=? ORDER BY update_time DESC,formula_id DESC",
                Long.class, color, StatusEnum.NORMAL.getCode());
        Integer disabledCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ink_formula WHERE color_no=? AND status=?",
                Integer.class, color, StatusEnum.DISABLE.getCode());
        var result = new LinkedHashMap<String, Object>();
        result.put("colorNo", color);
        result.put("enabledCount", enabledIds.size());
        result.put("disabledCount", disabledCount == null ? 0 : disabledCount);
        if (enabledIds.isEmpty()) {
            result.put("formula", null);
            result.put("selection", "NONE");
            result.put("message", disabledCount != null && disabledCount > 0
                    ? "该色号标准配方均已停用，请到配方库启用或手工填写原料"
                    : "该色号暂无标准配方，可手工填写原料");
            return result;
        }
        var formula = detail(enabledIds.getFirst());
        result.put("formula", formula);
        result.put("selection", enabledIds.size() > 1 ? "LATEST" : "SINGLE");
        result.put("message", enabledIds.size() > 1
                ? "该色号有 " + enabledIds.size() + " 条启用配方，已带出最近更新的「" + formula.get("name") + "」"
                : null);
        return result;
    }

    private List<Map<String, Object>> lines(long formulaId) {
        return jdbc.query("SELECT line_id AS lineId,material_id AS materialId,material_name AS materialName,grams,sort_order AS sortOrder "
                        + "FROM ink_formula_line WHERE formula_id=? ORDER BY sort_order,line_id",
                (rs, n) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("lineId", rs.getLong("lineId"));
                    row.put("materialId", rs.getLong("materialId"));
                    row.put("materialName", rs.getString("materialName"));
                    row.put("grams", rs.getBigDecimal("grams"));
                    row.put("sortOrder", rs.getInt("sortOrder"));
                    return row;
                }, formulaId);
    }

    private static Map<String, Object> header(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("formulaId", rs.getLong("formulaId"));
        row.put("colorNo", rs.getString("colorNo"));
        row.put("name", rs.getString("name"));
        row.put("status", rs.getInt("status"));
        row.put("remark", rs.getString("remark"));
        row.put("createBy", rs.getString("createBy"));
        row.put("updateBy", rs.getString("updateBy"));
        row.put("createTime", time(rs.getTimestamp("createTime")));
        row.put("updateTime", time(rs.getTimestamp("updateTime")));
        return row;
    }

    private static BigDecimal total(List<Map<String, Object>> lines) {
        return lines.stream().map(row -> (BigDecimal) row.get("grams")).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String time(Timestamp value) {
        return value == null ? null : value.toLocalDateTime().format(TIME);
    }
}
