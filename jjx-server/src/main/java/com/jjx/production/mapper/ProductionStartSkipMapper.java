package com.jjx.production.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.production.domain.entity.ProductionStartSkip;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/** 开工跳过审核（任务码 dev-20261219-024）。 */
@Mapper
public interface ProductionStartSkipMapper extends BaseMapper<ProductionStartSkip> {
    @Select("SELECT * FROM production_start_skip WHERE skip_id=#{id} FOR UPDATE")
    ProductionStartSkip selectForUpdate(@Param("id") Long id);

    /** 工单锁之后用当前读，避免 RR 下审批前的查询快照漏掉其他项的最新审核。 */
    @Select("SELECT * FROM production_start_skip WHERE order_id=#{orderId} AND consumed_time IS NULL ORDER BY skip_id DESC FOR UPDATE")
    List<ProductionStartSkip> activeForUpdate(@Param("orderId") Long orderId);

    @Update("UPDATE production_start_skip SET consumed_time=#{time} WHERE order_id=#{orderId} AND status=1 AND consumed_time IS NULL")
    int consumeApproved(@Param("orderId") Long orderId, @Param("time") java.time.LocalDateTime time);

    @Select("SELECT * FROM production_start_skip WHERE order_id=#{orderId} ORDER BY skip_id DESC")
    List<ProductionStartSkip> listByOrder(@Param("orderId") Long orderId);
}
