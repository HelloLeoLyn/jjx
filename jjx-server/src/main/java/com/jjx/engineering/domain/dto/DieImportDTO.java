package com.jjx.engineering.domain.dto;

import com.jjx.common.annotation.ExcelColumn;
import lombok.Data;

/**
 * 刀模导入 DTO（2026-09-21，刀模 Excel 导入功能）。
 *
 * <p>对应导入模板「刀模导入模板」的列；模板由 {@code ExcelUtils.downloadTemplate} 生成，
 * 表头即 {@link ExcelColumn#value()}。导入按刀模编号 upsert（存在则更新，不脱档）。</p>
 */
@Data
public class DieImportDTO {

    /** 刀模编号（唯一） */
    @ExcelColumn(value = "刀模编号", order = 1, required = true, comment = "如 JST-412，格式 字母-序号，重复则更新该刀模")
    private String dieNo;

    /** 刀模名称（空则取刀模编号） */
    @ExcelColumn(value = "刀模名称", order = 2, comment = "留空时自动用刀模编号填充")
    private String dieName;

    /** 用途 */
    @ExcelColumn(value = "用途", order = 3, comment = "如 面板外形刀 / 隔片刀 / 凹凸模")
    private String purpose;

    /** 规格参数 */
    @ExcelColumn(value = "规格参数", order = 4, comment = "如 300×200")
    private String specification;

    /** 版本 */
    @ExcelColumn(value = "版本", order = 5, comment = "如 V1，可留空")
    private String version;

    /** 数量（把） */
    @ExcelColumn(value = "数量(把)", order = 6, comment = "该刀模套装内刀模把数，可留空")
    private Integer quantity;

    /** 存放位置（标准库位名称或编码；已报废/已重做可留空） */
    @ExcelColumn(value = "存放位置", order = 7, comment = "WH-DIE 的标准库位名称或编码，如 A区-01架-01层-01格 或 DA-R01L01B01；已报废/已重做可留空")
    private String location;

    /** 小格号（1-99，可留空=整个大格） */
    @ExcelColumn(value = "小格号", order = 8, comment = "1-99 的格内序号，可留空；留空表示整个大格")
    private Integer slotNo;

    /** 入库日期 */
    @ExcelColumn(value = "入库日期", order = 9, comment = "格式 2013-10-16，可留空")
    private String stockInDate;

    /** 状态（可用/维护中/停用/报废/已重做，留空默认可用） */
    @ExcelColumn(value = "状态", order = 10, comment = "可用/维护中/停用/已重做/报废，留空默认 可用")
    private String status;

    /** 共用刀模号（写入备注） */
    @ExcelColumn(value = "共用刀模号", order = 11, comment = "与哪个刀模共用，如 JST-410，可留空；会写入备注")
    private String shareDieNo;

    /** 备注 */
    @ExcelColumn(value = "备注", order = 12, comment = "≤500 字，超长会截断")
    private String remark;
    @ExcelColumn(value="管理方式",order=13,comment="整套/单把；旧模板留空保持历史口径，整套须填总把数，单把总数1")
    private String managementMode;
    @ExcelColumn(value="套装标识",order=14,comment="如A套/B套，同机种不同实体使用不同刀模编号")
    private String setLabel;
}
