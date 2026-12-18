package com.jjx.inventory.master;

import lombok.Data;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 完整主数据表单；类型与模板ID由服务端沿分类树解析。 */
@Data
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
public class MaterialMasterDTO {
    private Long materialId;
    private String materialCode;
    private Long categoryId;
    /** 服务端由属性与分类派生，不接受独立写入。 */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private Long templateId;
    private BigDecimal widthMm;
    private BigDecimal lengthMm;
    private BigDecimal thicknessMm;
    private String sizeUnit;
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private String specBasis;
    /** 来自 BOM 快速建档：仅放宽“颜色”必填，其它必填仍校验（dev-20261029-016）。 */
    private Boolean fromBom;
    /** 调配页油墨原料快速建档；仅新建，库存单位固定 G，不改变历史档案。 */
    private Boolean inkQuickCreate;
    /** 克重 g/m²：与厚度二选一，填了即判定为克重口径。 */
    private BigDecimal grammage;
    /** 厚度公差 ±mm。 */
    private BigDecimal thicknessTolerance;

    private String materialName;
    private String materialMeta;
    private String materialForm;
    private String model;
    private String color;
    private String brand;
    private String unit;
    private com.jjx.inventory.measurement.MeasurementPolicy measurementPolicy;
    /** Distinguish omitted legacy input from an explicit unconfigured policy when copying. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private boolean measurementPolicySupplied;
    @com.fasterxml.jackson.annotation.JsonSetter("measurementPolicy")
    public void setMeasurementPolicy(com.jjx.inventory.measurement.MeasurementPolicy policy) {
        this.measurementPolicy = policy;
        this.measurementPolicySupplied = true;
    }
    private Map<String, Object> attributeJson;
    private Boolean isCustomerSupplied;
    private Boolean isSample;
    private String searchKeywords;
    private String remark;
    private Long supplierId;
    private String supplierName;
    /** 供应商侧品名/叫法 */
    private String supplierMaterialName;
    private Long defaultWarehouseId;
    private Long defaultLocationId;
    private BigDecimal safeStock;
    private BigDecimal maxStock;
    private BigDecimal reorderPoint;
    private BigDecimal standardPrice;
    private Integer leadTime;
    private Boolean batchControl;
    private Integer shelfLife;
    private Integer expiryAlertDays;
    private List<Long> tagIds;
    /** 改库存单位前显式确认：同步更新 BOM 行单位字段（数量不换算，需人工复核）。 */
    private Boolean syncReferences;
}
