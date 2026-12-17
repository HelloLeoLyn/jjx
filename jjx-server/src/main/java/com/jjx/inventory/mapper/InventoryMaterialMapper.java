package com.jjx.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.inventory.domain.InventoryMaterial;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Insert;

import java.math.BigDecimal;
import java.util.List;

/**
 * 物料主数据Mapper接口
 */
@Mapper
public interface InventoryMaterialMapper extends BaseMapper<InventoryMaterial> {

    @Select("SELECT category_id, category_code, category_name, category_path, name_path, parent_id FROM inventory_material_category WHERE category_id = #{id}")
    java.util.Map<String, Object> selectCategory(@Param("id") Long id);

    @Select("SELECT category_id, category_code, category_name, category_path, name_path, parent_id FROM inventory_material_category WHERE category_code = #{value} OR category_name = #{value} LIMIT 1")
    java.util.Map<String, Object> findCategory(@Param("value") String value);

    @Select("SELECT field_key FROM inventory_material_required_field WHERE category_code = #{code} AND required = 1")
    List<String> selectRequiredFields(@Param("code") String code);

    @Insert("INSERT INTO inventory_material_required_field (category_code, field_key, required) " +
            "VALUES (#{code}, #{field}, #{required}) ON DUPLICATE KEY UPDATE required = VALUES(required)")
    int upsertRequiredField(@Param("code") String code, @Param("field") String field,
                            @Param("required") boolean required);

    @Update("UPDATE inventory_material_category SET remark = #{remark} WHERE category_id = #{id}")
    int updateCategoryRemark(@Param("id") Long id, @Param("remark") String remark);

    @Update("UPDATE inventory_material_category SET color_multi = #{value} WHERE category_id = #{id}")
    int updateCategoryColorMulti(@Param("id") Long id, @Param("value") String value);

    /** 属性保存使用所选分类的模板，不采信客户端template_id。 */
    @Select("SELECT template_id FROM inventory_attribute_template WHERE category_id = #{id}")
    Long selectTemplateId(@Param("id") Long id);

    /** 无分类返回null，调用方不得默认填原料/辅料。 */
    default String materialTypeOf(Long categoryId) {
        return com.jjx.inventory.util.MaterialClassification.materialTypeOf(categoryId == null ? null : selectCategory(categoryId));
    }

    /**
     * 根据物料编码查询
     */
    @Select("SELECT * FROM inventory_material WHERE material_code = #{materialCode}")
    InventoryMaterial selectByCode(@Param("materialCode") String materialCode);


    /** 存量物料最大流水号（6 位数字段）；清库后兜底，避免新增从 1 撞存量（dev-20261010） */
    @Select("SELECT COALESCE(MAX(CAST(RIGHT(material_code, 6) AS UNSIGNED)), 0) FROM inventory_material WHERE material_code REGEXP '^[A-Za-z]+[0-9]{6}$'")
    Long selectMaxCodeSequence();
    /**
     * 查询库存预警物料（低于安全库存）
     */
    @Select("SELECT * FROM inventory_material WHERE current_stock < safe_stock AND safe_stock > 0 AND status = 'active'")
    List<InventoryMaterial> selectLowStockMaterials();

    /**
     * 查询即将过期的物料（关联库存表）
     */
    @Select("SELECT DISTINCT m.* FROM inventory_material m " +
            "INNER JOIN inventory_stock s ON m.material_id = s.material_id " +
            "WHERE s.expiry_date <= DATE_ADD(CURDATE(), INTERVAL m.expiry_alert_days DAY) " +
            "AND s.expiry_date IS NOT NULL AND m.status = 'active'")
    List<InventoryMaterial> selectExpiringMaterials();

    /**
     * 更新物料当前库存
     */
    @Update("UPDATE inventory_material SET current_stock = current_stock + #{quantity} " +
            "WHERE material_id = #{materialId}")
    int updateStock(@Param("materialId") Long materialId, @Param("quantity") BigDecimal quantity);

    /**
     * 批量更新物料状态
     */
    @Update("UPDATE inventory_material SET status = #{status}, update_time = NOW() " +
            "WHERE material_id IN (${ids})")
    int batchUpdateStatus(@Param("ids") String ids, @Param("status") String status);

}
