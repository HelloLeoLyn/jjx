package com.jjx.sales.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.sales.domain.entity.SalesSampleProcess;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 打样工序历史记录Mapper
 */
@Mapper
public interface SalesSampleProcessMapper extends BaseMapper<SalesSampleProcess> {
    String DISPLAY_SELECT="SELECT p.*,NULL AS artworkNo,NULL AS artworkVersionNo,"
            + "NULL AS defaultPlateNo,NULL AS defaultFrameNo FROM sales_sample_process p ";
    @Select("SELECT * FROM sales_sample_process WHERE process_id=#{id} FOR UPDATE")
    SalesSampleProcess selectForUpdate(@Param("id") Long id);

    default java.util.Map<String,Object> planningVersion(Long versionId,Long orderId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        return null;
    }

    @Select("SELECT p.plate_no AS plateNo,f.frame_no AS frameNo,p.version_id AS versionId,p.film_copy_id AS filmId,p.stretch_id AS stretchId,"
            + "s.mesh,s.tension_n_cm AS tensionNcm,p.position FROM engineering_screen_plate p "
            + "JOIN engineering_screen_frame f ON f.frame_id=p.frame_id "
            + "JOIN print_frame_stretch s ON s.stretch_id=p.stretch_id WHERE p.plate_id=#{plateId}")
    java.util.Map<String,Object> executionPlate(@Param("plateId") Long plateId);

    @org.apache.ibatis.annotations.Insert("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,is_active) "
            + "VALUES('ARTWORK',#{artworkId},#{productId},1) ON DUPLICATE KEY UPDATE is_active=1")
    int linkArtworkProduct(@Param("artworkId") Long artworkId,@Param("productId") Long productId);

    default Long lockArtworkVersion(Long id) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        return null;
    }

    @Select("SELECT process_id FROM sales_sample_process WHERE actual_plate_id=#{plateId} AND status=#{activeStatus} AND process_id != #{processId} FOR UPDATE")
    List<Long> otherSampleUses(@Param("plateId") Long plateId,@Param("processId") Long processId,@Param("activeStatus") Integer activeStatus);

    @Select("SELECT segment_id FROM print_use_segment WHERE open_plate_id=#{plateId} FOR UPDATE")
    List<Long> productionUses(@Param("plateId") Long plateId);

    @Select("SELECT o.*,s.sample_status,s.sample_round,s.engineering_note FROM sales_order o "
            + "JOIN sales_sample_order s ON s.order_id=o.order_id WHERE o.order_id=#{id} AND o.deleted=0 FOR UPDATE")
    com.jjx.sales.domain.entity.SalesOrder lockSampleProfile(@Param("id") Long id);

    /**
     * 查询样品单所有工序记录（按时间正序）
     */
    @Select(DISPLAY_SELECT+"WHERE p.order_id = #{orderId} ORDER BY p.process_id ASC")
    List<SalesSampleProcess> selectByOrderId(@Param("orderId") Long orderId);

    /**
     * 查询样品单指定轮次工序记录（DEV-500 按轮次展示）
     */
    @Select(DISPLAY_SELECT+"WHERE p.order_id = #{orderId} AND p.round_no = #{roundNo} ORDER BY p.process_id ASC")
    List<SalesSampleProcess> selectByOrderAndRound(@Param("orderId") Long orderId, @Param("roundNo") Integer roundNo);
}
