package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/** 油墨标准配方写模型（聚合根 ink_formula + 明细 ink_formula_line）；不写库存、不写账本。 */
@Repository
@RequiredArgsConstructor
public class InkFormulaRepository {
    private final JdbcTemplate jdbc;

    /** 配方行（已校验并为排序/名称快照归一）。 */
    public record Line(long materialId, String materialName, BigDecimal grams, int sortOrder) {}

    /** 锁住配方头；不存在时给业务提示，避免更新/启停/删除落到空数据。 */
    public void lock(long formulaId) {
        var rows = jdbc.queryForList("SELECT formula_id FROM ink_formula WHERE formula_id=? FOR UPDATE", Long.class, formulaId);
        if (rows.isEmpty()) throw new BusinessException("配方不存在");
    }

    public long create(String colorNo, String name, int status, String remark, List<Line> lines, String actor) {
        jdbc.update("INSERT INTO ink_formula(color_no,name,status,remark,create_by,update_by,create_time,update_time) "
                        + "VALUES(?,?,?,?,?,?,NOW(3),NOW(3))",
                colorNo, name, status, remark, actor, actor);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) throw new BusinessException("新建配方失败");
        saveLines(id, lines);
        return id;
    }

    public void update(long formulaId, String colorNo, String name, int status, String remark, List<Line> lines, String actor) {
        int changed = jdbc.update("UPDATE ink_formula SET color_no=?,name=?,status=?,remark=?,update_by=?,update_time=NOW(3) WHERE formula_id=?",
                colorNo, name, status, remark, actor, formulaId);
        if (changed != 1) throw new BusinessException(409, "配方已变化，请刷新后重试");
        jdbc.update("DELETE FROM ink_formula_line WHERE formula_id=?", formulaId);
        saveLines(formulaId, lines);
    }

    public void status(long formulaId, int status, String actor) {
        int changed = jdbc.update("UPDATE ink_formula SET status=?,update_by=?,update_time=NOW(3) WHERE formula_id=?",
                status, actor, formulaId);
        if (changed != 1) throw new BusinessException(409, "配方已变化，请刷新后重试");
    }

    public void delete(long formulaId) {
        jdbc.update("DELETE FROM ink_formula_line WHERE formula_id=?", formulaId);
        int changed = jdbc.update("DELETE FROM ink_formula WHERE formula_id=?", formulaId);
        if (changed != 1) throw new BusinessException(409, "配方已变化，请刷新后重试");
    }

    private void saveLines(long formulaId, List<Line> lines) {
        for (var line : lines) {
            jdbc.update("INSERT INTO ink_formula_line(formula_id,material_id,material_name,grams,sort_order) VALUES(?,?,?,?,?)",
                    formulaId, line.materialId(), line.materialName(), line.grams(), line.sortOrder());
        }
    }
}
