package com.jjx.engineering.printing.ink;

/**
 * 油墨罐状态：CANCELLED=撤销调配（原料出库与油墨入库已红冲，区别于 VOID=报废且原料不退）。
 * 生成列 active_location_code/active_slot_no 只对 AVAILABLE 生效，撤销/报废都释放位置占用。
 */
public enum InkBatchStatus { AVAILABLE, EXHAUSTED, VOID, CANCELLED }
