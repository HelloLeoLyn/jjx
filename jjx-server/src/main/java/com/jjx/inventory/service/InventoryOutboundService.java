package com.jjx.inventory.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.dto.query.OutboundQueryDTO;
import com.jjx.inventory.dto.vo.OutboundVO;
import com.jjx.inventory.dto.vo.PickOrderPrintVO;

import java.util.List;
import java.util.Map;

/**
 * 出库服务接口
 */
public interface InventoryOutboundService extends IService<InventoryOutboundOrder> {

    /**
     * 分页查询出库单
     */
    IPage<OutboundVO> page(OutboundQueryDTO query);

    /**
     * 获取出库单详情
     */
    OutboundVO getDetail(Long outboundId);

    PickOrderPrintVO getPickOrderPrint(Long outboundId);

    /**
     * 创建出库单
     */
    Long create(Map<String, Object> params);

    /**
     * 确认出库（执行库存扣减）
     */
    boolean confirm(Long outboundId, Long operatorId, String operatorName);

    /** 红冲单来源类型：source_id 指向原出库单ID，原单保留。 */
    String REVERSAL_SOURCE = "outbound_reversal";

    /**
     * 取消出库单（仅未完成单据）
     */
    boolean cancel(Long outboundId, String reason);

    /**
     * 已完成出库红冲：生成 -R 反向出库单并逐条退回原批次/库位、写红冲流水（原单与原流水保留）。
     * 幂等：已存在红冲单时返回已有红冲单ID。
     */
    Long reverse(Long outboundId, String reason);

    /**
     * 提交审批
     */
    boolean submitApprove(Long outboundId);

    /**
     * 审批通过
     */
    boolean approve(Long outboundId, Long approverId, String approverName, String remark);

    /**
     * 审批驳回
     */
    boolean reject(Long outboundId, Long approverId, String approverName, String remark);

    /**
     * 生产领料（从生产工单创建）
     */
    Long createFromProduction(Long workOrderId);

    /**
     * 2026-08-18：领料预览调整版（adjustedItems 可选，仅可少领）
     */
    Long createFromProduction(Long workOrderId, java.util.List<java.util.Map<String, Object>> adjustedItems);

    /** 按制造 BOM 展开行创建领料单：items=[{rowKey,materialId,quantity,bomItemId}]。 */
    Long createFromProductionExpanded(Long workOrderId, java.util.List<java.util.Map<String, Object>> items,
                                      String overIssueReason);

    /** 超领：允许调整量超过需求（上限=可用库存），需填写超领原因并走审批。 */
    Long createFromProduction(Long workOrderId, java.util.List<java.util.Map<String, Object>> adjustedItems,
                              String overIssueReason);

    /**
     * 2026-08-18：领料预览（BOM展开+可用量+替代料）
     */
    java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId);

    /** 报废补产领料预览：按本次补产数量展开BOM，不扣减原工单已领数量。 */
    /** dev-20261022-019：groupBy=GROUP 按组合聚合，null/FLAT 为原平铺 */
    java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId,
            java.math.BigDecimal supplementQuantity, String groupBy);

    /** includeMfg=true 时按制造 BOM 展开二级原料行（level/parentRowKey/rowKey）。 */
    java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId,
            java.math.BigDecimal supplementQuantity, String groupBy, boolean includeMfg);

    /** 料件层默认需求行（按指定BOM与本次生产数量展开，不读取工单已领量）。 */
    java.util.List<java.util.Map<String, Object>> previewMaterialRows(Long bomId,
            java.math.BigDecimal outputQuantity, boolean includeMfg);

    /** 按项目剩余量展开根BOM料件行：processId -> 该项目抵扣后的剩余台数。 */
    java.util.List<java.util.Map<String, Object>> previewMaterialRows(Long bomId,
            java.math.BigDecimal outputQuantity, boolean includeMfg, java.util.Map<Long, java.math.BigDecimal> projectRemaining);

    java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId,
                                                              java.math.BigDecimal supplementQuantity);

    /**
     * 追加领料（033定稿：多次领料，去幂等）
     * 出库单号 PICK-{工单号}-{序号}；每次填本次领料数量，Σ累计领料 ≤ BOM需求量
     * @param workOrderId 工单ID
     * @param items 本次领料明细 [{materialId, materialCode, materialName, quantity}]
     * @return 出库单ID
     */
    Long createProductionPick(Long workOrderId, java.util.List<java.util.Map<String, Object>> items);

    /** 生产领料按 FIFO 分配到库存批次/库位（幂等：已分配的明细跳过）。 */
    java.util.Map<String, Object> allocateProductionPick(Long outboundId);

    /** 创建用料计算页提交的原料/替代料分配，保留 BOM 对应项与需求抵扣量。 */
    Long createCalculatedProductionPick(Long workOrderId, java.util.List<java.util.Map<String, Object>> items);

    Long createProductionSupplement(Long workOrderId, String reasonType, String reason, Long ncrId,
                                    java.math.BigDecimal productionQuantity,
                                    java.util.List<java.util.Map<String, Object>> items);

    /** 返工补料：独立于 BOM 定额，必须关联 NCR 并记录审批人。 */
    Long createReworkSupplement(Long workOrderId, Long ncrId, String approvedBy,
                                java.util.List<java.util.Map<String, Object>> items);

    /**
     * 查询工单剩余可领料量（033：剩余需求量 = BOM需求量 - Σ已领料量）
     */
    java.util.List<java.util.Map<String, Object>> getPickRemaining(Long workOrderId);

    /**
     * 打样领料预览（样品 BOM 展开 + 匹配物料 + 可用量；dev-20260929-023）
     */
    java.util.List<java.util.Map<String, Object>> previewSamplePick(Long sampleOrderId);

    /**
     * 打样领料（从样品单创建；复用出库/预占/确认发料链路；单号 PICK-{样品单号}-{序号}）
     * @param items 本次领料明细 [{materialId, materialCode, materialName, quantity}]（允许手工调整）
     */
    Long createSamplePick(Long sampleOrderId, java.util.List<java.util.Map<String, Object>> items);

    /**
     * 打样备料状态（按 source_type=sample 的出库单派生；dev-20261110-003）
     * state: NONE 未备料 / PARTIAL 备料中 / FULL 齐套
     */
    java.util.Map<String, Object> samplePickStatus(Long sampleOrderId);

    /**
     * 销售出库（从销售订单创建）
     */
    Long createFromSales(Long salesOrderId);

    /**
     * 销售出库（按发货单明细，分批发货）
     */
    Long createFromSalesByDelivery(Long deliveryId);

    /**
     * 查询待审批的出库单
     */
    List<OutboundVO> getPendingApproval();

    /**
     * 查询指定日期范围内的出库单
     */
    List<OutboundVO> getByDateRange(String startDate, String endDate);

    /**
     * 根据来源单据查询出库单
     */
    OutboundVO getBySource(String sourceType, Long sourceId);

    /**
     * 某产品关联的领料出库单（打样领料 source_type='sample' + 生产领料 source_type='work_order'）；只读（dev-20261011-026）。
     */
    java.util.List<java.util.Map<String, Object>> listPickByProduct(Long productId);

    /** 2026-09-08 部分领料修正：统计工单已有领料出库单数量（0=首张领料单；>0=追加补领） */
    long countPickOrders(Long workOrderId);

    /**
     * 更新出库单状态
     */
    boolean updateStatus(Long outboundId, Integer status);

    /**
     * 更新出库单（含明细，DEV-695）
     */
    boolean update(Map<String, Object> params);

    /**
     * 分页查询出库单（旧方法，兼容性）
     */
    IPage<InventoryOutboundOrder> pageQuery(Map<String, Object> params);

    /**
     * 获取出库单详情（旧方法，兼容性）
     */
    Map<String, Object> getDetail(Map<String, Object> params);

    /**
     * 导出入库单PDF（单张表单）
     */

}
