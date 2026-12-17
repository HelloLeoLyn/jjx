package com.jjx.engineering.printing.ink;

/** 油墨流水类型；direction 单独表达方向，grams 恒为正。 */
public enum InkLedgerType {
    /** 调配入库：新建调配时按配方总重入账。 */
    IN,
    /** 工单/打样领用出库。 */
    OUT,
    /** 作废/报废出库，把当前罐结存一次清零。 */
    WRITE_OFF,
    /** 盘点调整，可正可负，必须带原因。 */
    ADJUST,
    /** 红冲纠错：引用原流水反向记账，不改原行。 */
    REVERSE,
    /** 领用退回：按原领用流水退回未使用油墨，原 OUT 保留。 */
    RETURN
}
