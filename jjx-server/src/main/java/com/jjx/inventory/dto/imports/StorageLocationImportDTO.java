package com.jjx.inventory.dto.imports;

import com.jjx.common.annotation.ExcelColumn;
import lombok.Data;

/**
 * 库位导入DTO
 * 2026-12-13（dev-20261213-016）：按段导入，与页面/接口共用同一标准校验；
 * 编码一律由 区/架/层/格 段生成，文件中不接受自定义编码。
 */
@Data
public class StorageLocationImportDTO {

    @ExcelColumn(value = "区域", order = 1, required = true, comment = "单个大写字母 A-Z，例如 F")
    private String areaCode;

    @ExcelColumn(value = "架", order = 2, comment = "两位数字，例如 01；留空表示到区为止")
    private String shelfCode;

    @ExcelColumn(value = "层", order = 3, comment = "两位数字，例如 03；须先填架")
    private String levelCode;

    @ExcelColumn(value = "格", order = 4, comment = "两位数字，例如 02；须先填层")
    private String positionCode;

    @ExcelColumn(value = "临时位名称", order = 5, comment = "临时位专用，≤20字且不含 |；填写后类型自动为临时位")
    private String tempName;

    @ExcelColumn(value = "库位类型", order = 6, comment = "普通库位/冷冻库位/易燃库位/贵重库位/临时位，留空为普通")
    private String locationType;

    @ExcelColumn(value = "容量", order = 7, comment = "最大容量，可不填")
    private String capacity;

    @ExcelColumn(value = "宽度", order = 8, comment = "宽度(cm)，可不填")
    private String width;

    @ExcelColumn(value = "高度", order = 9, comment = "高度(cm)，可不填")
    private String height;

    @ExcelColumn(value = "深度", order = 10, comment = "深度(cm)，可不填")
    private String depth;

    @ExcelColumn(value = "排序", order = 11, comment = "排序序号")
    private String sortOrder;

    @ExcelColumn(value = "备注", order = 12, comment = "备注信息")
    private String remark;
}
