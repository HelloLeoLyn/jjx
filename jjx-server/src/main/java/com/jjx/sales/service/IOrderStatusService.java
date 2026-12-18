package com.jjx.sales.service;

import com.jjx.sales.domain.dto.ReviewDTO;
import com.jjx.sales.domain.entity.SalesDelivery;
import com.jjx.sales.domain.vo.ReviewHistoryVO;
import com.jjx.sales.domain.vo.ReviewStatusVO;
import com.jjx.sales.domain.vo.ProductionPlanVersionCheckVO;
import com.jjx.sales.domain.vo.PlanPrecheckVO;
import com.jjx.sales.domain.vo.PlanGenerateResultVO;
import com.jjx.sales.domain.vo.PlanResourceDetailVO;
import com.jjx.sales.domain.vo.PendingPlanOrderVO;
import com.jjx.sales.domain.vo.ProductionSubmitPrecheckVO;
import com.jjx.sales.domain.vo.ProductionSubmitResultVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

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

    /** 待排产列表：已回签、未生成活动 PLAN 的销售订单（dev-20261215-004）。 */
    Page<PendingPlanOrderVO> pagePendingPlanOrders(int pageNum, int pageSize);

    /** 统一排产前检查：硬性项 + 齐套/成品/原料提示项（dev-20261215-004）。 */
    PlanPrecheckVO precheckProductionPlan(Long orderId);

    /** 统一生成生产计划并在同一动作尝试齐套/成品预留/原料占用（dev-20261215-004）。 */
    PlanGenerateResultVO generateProductionPlan(Long orderId, boolean confirmVersion);

    /** 提交生产前检查（dev-20261217-021）：客户回签为入口前提，资源/资料只提醒。 */
    default ProductionSubmitPrecheckVO precheckProductionSubmit(Long orderId) {
        throw new UnsupportedOperationException("precheckProductionSubmit 未实现");
    }

    /** 提交生产并自动为每个产品生成生产计划/待补资料（dev-20261217-021）。 */
    default ProductionSubmitResultVO submitProduction(Long orderId, boolean confirmVersion) {
        throw new UnsupportedOperationException("submitProduction 未实现");
    }

    /** 计划资源占用明细（dev-20261215-004）。 */
    PlanResourceDetailVO getPlanResourceDetail(Long salesOrderId);

    /** 重试本单齐套检查（dev-20261215-004）。 */
    PlanResourceDetailVO retryPlanCheck(Long salesOrderId);

    /** 重试成品预留 + 原料占用（dev-20261215-004）。 */
    PlanResourceDetailVO retryPlanResources(Long salesOrderId);
    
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
