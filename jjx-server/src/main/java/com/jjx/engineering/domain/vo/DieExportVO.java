package com.jjx.engineering.domain.vo;

import com.jjx.common.annotation.ExcelColumn;
import lombok.Data;

import java.time.LocalDate;

/**
 * 刀模台账导出视图对象（dev-20261202-006）。
 *
 * <p>列与刀模列表保持一致；状态导出中文名，关联产品导出「编码 名称；…」。</p>
 */
@Data
public class DieExportVO {

    @ExcelColumn(value = "刀模编号", order = 1)
    private String dieNo;

    @ExcelColumn(value = "名称", order = 2)
    private String dieName;

    @ExcelColumn(value = "用途", order = 3)
    private String purpose;

    @ExcelColumn(value = "规格", order = 4)
    private String specification;

    @ExcelColumn(value = "版本", order = 5)
    private String version;

    @ExcelColumn(value = "数量(把)", order = 6)
    private Integer quantity;

    @ExcelColumn(value = "存放位置", order = 7)
    private String location;

    @ExcelColumn(value = "入库日期", order = 8)
    private LocalDate stockInDate;

    @ExcelColumn(value = "状态", order = 9)
    private String status;

    @ExcelColumn(value = "关联产品", order = 10)
    private String productRefs;

    @ExcelColumn(value = "备注", order = 11)
    private String remark;

    @ExcelColumn(value = "库位编码", order = 12)
    private String locationCode;

    @ExcelColumn(value = "库位名称", order = 13)
    private String locationName;

    @ExcelColumn(value = "小格号", order = 14)
    private Integer slotNo;
    @ExcelColumn(value="管理方式",order=30)
    private String managementMode;
    @ExcelColumn(value="套装标识",order=31)
    private String setLabel;
}
