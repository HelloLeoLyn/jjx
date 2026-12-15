package com.jjx.sales.service;

import com.jjx.sales.domain.dto.ReviewDTO;
import com.jjx.sales.domain.entity.SalesDelivery;
import com.jjx.sales.domain.vo.ReviewHistoryVO;
import com.jjx.sales.domain.vo.ReviewStatusVO;
import com.jjx.sales.domain.vo.ProductionPlanVersionCheckVO;

import java.util.List;

public interface IOrderStatusService {

    /**
     * 提交审核
     */
    void submitReview(Long orderId);

    /**
     * 开始审核
     */
    void startReview(Long orderId);

    /**
     * 审核通过
     */
    void approveOrder(ReviewDTO reviewDTO);

    /**
     * 审核驳回
     */
    void rejectOrder(ReviewDTO reviewDTO);


    /**
     * 重新提交（驳回后重新编辑提交）
     */
    void resubmit(Long orderId);

    /**
     * 取消订单
     */
    void cancelOrder(Long orderId, String reason);

    /**
     * 生成生产计划（标准模式：SO→PLAN→审批→转工单）
     */
    void createProductionPlan(Long orderId);

    /**
     * 生成生产计划；confirmVersion=true 表示已由有权限人员二次确认按最新已发布版本继续排产。
     */
    void createProductionPlan(Long orderId, boolean confirmVersion);

    /**
     * 排产前规范版本检查：更新未发布版本、客户回签确认版本一致性。
     */
    ProductionPlanVersionCheckVO checkProductionPlanVersions(Long orderId);
    
    /**
     * 完成订单 - 已发货订单完结（SHIPPED -> COMPLETED）
     */
    void completeOrder(Long orderId);

    /**
     * 发货（025：IN_PRODUCTION→SHIPPED）
     */
    default void shipOrder(Long orderId) {
        shipOrder(orderId, null);
    }

    /**
     * 创建待发货单及OQC检验批；delivery为空时使用订单默认交货信息，不直接出库。
     */
    void shipOrder(Long orderId, SalesDelivery delivery);

    /**
     * 获取订单审核状态
     */
    ReviewStatusVO getReviewStatus(Long orderId);

    /**
     * 获取订单审核历史
     */
    List<ReviewHistoryVO> getReviewHistory(Long orderId);
}
