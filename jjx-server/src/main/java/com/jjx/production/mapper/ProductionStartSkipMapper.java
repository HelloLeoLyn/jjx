package com.jjx.production.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.production.domain.entity.ProductionStartSkip;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 开工跳过审核（任务码 dev-20261219-024）。 */
@Mapper
public interface ProductionStartSkipMapper extends BaseMapper<ProductionStartSkip> {
    @Select("SELECT * FROM production_start_skip WHERE skip_id=#{id} FOR UPDATE")
    ProductionStartSkip selectForUpdate(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM production_start_skip WHERE order_id=#{orderId} AND check_code=#{checkCode} AND status=0")
    int countPending(@Param("orderId") Long orderId, @Param("checkCode") String checkCode);

    @Select("SELECT COUNT(*) FROM production_start_skip WHERE order_id=#{orderId} AND check_code=#{checkCode} AND status=1")
    int countApproved(@Param("orderId") Long orderId, @Param("checkCode") String checkCode);

    @Select("SELECT * FROM production_start_skip WHERE order_id=#{orderId} ORDER BY skip_id DESC")
    List<ProductionStartSkip> listByOrder(@Param("orderId") Long orderId);
}
