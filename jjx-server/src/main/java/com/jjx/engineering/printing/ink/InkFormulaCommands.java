package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.util.List;

/** 油墨标准配方命令（dev-20261216-018）：配方只是调配页填充原料行的模板，不触发扣料。 */
public final class InkFormulaCommands {
    private InkFormulaCommands() {}

    /** 配方原料行输入：materialId + 每标准批克数（g）；名称快照由服务端按物料档案回填。 */
    public record Line(Long materialId, BigDecimal grams) {}

    /**
     * 配方保存：色号必填；name 为空时用色号；status 缺省为启用（1）；
     * lines 1~100 行，同一份配方内原料不得重复。
     */
    public record Save(String colorNo, String name, Integer status, String remark, List<Line> lines) {}

    /** 启停：true=启用（1），false=停用（0）。 */
    public record Status(Boolean enabled) {}
}
