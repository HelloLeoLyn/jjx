package com.jjx.production.controller;

import com.jjx.common.constant.LogActions;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.core.result.Result;
import com.jjx.production.domain.dto.ConvertPlanToWorkOrdersDTO;
import com.jjx.production.domain.dto.ProductionOrderCreateDTO;
import com.jjx.production.domain.dto.ProductionOrderQueryDTO;
import com.jjx.production.domain.dto.ProductionOrderUpdateDTO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import com.jjx.production.domain.vo.OrderStatisticsVO;
import com.jjx.production.domain.vo.ProductionOrderVO;
import com.jjx.production.domain.vo.ProductionPlanConvertCheckVO;
import com.jjx.production.service.ProductionOrderService;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 生产工单控制器
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/production/order")
@Tag(name = "生产工单管理")
public class ProductionOrderController {

    private final ProductionOrderService productionOrderService;
    private final com.jjx.production.service.ProductionStartSkipService productionStartSkipService;

    @Operation(summary = "创建生产工单")
    @PostMapping
    @Log(module = "生产工单管理", businessType = BusinessType.INSERT, bizType = "'production_order'", bizId = "#result.data", action = LogActions.PROD_ORDER_CREATE)
    @SaCheckPermission("production:order:add")
    public Result<Long> createOrder(@Validated @RequestBody ProductionOrderCreateDTO createDTO) {
        Long orderId = productionOrderService.createOrder(createDTO);
        return Result.success(orderId);
    }

    @Operation(summary = "更新生产工单")
    @PutMapping
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#updateDTO.orderId", action = LogActions.PROD_ORDER_EDIT)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> updateOrder(@Validated @RequestBody ProductionOrderUpdateDTO updateDTO) {
        boolean success = productionOrderService.updateOrder(updateDTO);
        return Result.success(success);
    }

    @Operation(summary = "删除生产工单")
    @DeleteMapping("/{orderId}")
    @Log(module = "生产工单管理", businessType = BusinessType.DELETE, bizType = "'production_order'", bizId = "#orderId", action = LogActions.PROD_ORDER_DELETE)
    @SaCheckPermission("production:order:delete")
    public Result<Boolean> deleteOrder(@PathVariable Long orderId) {
        boolean success = productionOrderService.deleteOrder(orderId);
        return Result.success(success);
    }

    @Operation(summary = "批量删除生产工单")
    @DeleteMapping("/batch")
    @Log(module = "生产工单管理", businessType = BusinessType.DELETE, bizType = "'production_order'", bizId = "#orderIds[0]", action = LogActions.PROD_ORDER_BATCH_DELETE)
    @SaCheckPermission("production:order:delete")
    public Result<Boolean> batchDeleteOrder(@RequestBody List<Long> orderIds) {
        boolean success = productionOrderService.batchDeleteOrder(orderIds);
        return Result.success(success);
    }

    @Operation(summary = "根据ID获取生产工单详情")
    @GetMapping("/{orderId}")
    public Result<ProductionOrderVO> getOrderById(@PathVariable Long orderId) {
        ProductionOrderVO orderVO = productionOrderService.getOrderById(orderId);
        return Result.success(orderVO);
    }

    @Operation(summary = "根据编码获取生产工单详情")
    @GetMapping("/code/{orderCode}")
    public Result<ProductionOrderVO> getOrderByCode(@PathVariable String orderCode) {
        ProductionOrderVO orderVO = productionOrderService.getOrderByCode(orderCode);
        return Result.success(orderVO);
    }

    @Operation(summary = "查询生产工单列表")
    @GetMapping("/list")
    public Result<List<ProductionOrderVO>> queryOrderList(ProductionOrderQueryDTO queryDTO) {
        List<ProductionOrderVO> orderList = productionOrderService.queryOrderList(queryDTO);
        return Result.success(orderList);
    }

    @Operation(summary = "分页查询生产工单")
    @GetMapping("/page")
    public Result<Page<ProductionOrderVO>> queryOrderPage(ProductionOrderQueryDTO queryDTO) {
        Page<ProductionOrderVO> orderPage = productionOrderService.queryOrderPage(queryDTO);
        return Result.success(orderPage);
    }

    @Operation(summary = "启动生产工单")
    @PutMapping("/{orderId}/start")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).IN_PROGRESS.getLabel()", detail = "#attachmentIds", action = LogActions.PROD_ORDER_START)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> startOrder(@PathVariable Long orderId,
                                      @RequestBody(required = false) com.jjx.production.domain.dto.ProductionStartDTO command,
                                      // 兼容旧客户端附件编号，同时供 @Log SpEL 留痕
                                      @RequestParam(required = false) String attachmentIds) {
        boolean success = productionOrderService.startOrder(orderId,
                (command == null ? com.jjx.production.domain.dto.ProductionStartDTO.empty() : command).withLegacyAttachments(attachmentIds));
        return Result.success(success);
    }

    @GetMapping("/{orderId}/start-preview")
    @SaCheckPermission("production:order:edit")
    public Result<com.jjx.production.domain.vo.ProductionStartPreviewVO> previewStart(@PathVariable Long orderId) {
        return Result.success(productionOrderService.previewStart(orderId));
    }

    @Operation(summary = "申请开工跳过网版/刀模")
    @PostMapping("/{orderId}/start-skips")
    @SaCheckPermission("production:order:start:skip:apply")
    public Result<com.jjx.production.domain.entity.ProductionStartSkip> applyStartSkip(
            @PathVariable Long orderId,
            @RequestBody com.jjx.production.domain.dto.ProductionStartSkipDTO.Apply input) {
        return Result.success(productionStartSkipService.apply(orderId, input));
    }

    @Operation(summary = "查询开工跳过申请历史")
    @GetMapping("/{orderId}/start-skips")
    @SaCheckPermission("production:order:view")
    public Result<List<com.jjx.production.domain.entity.ProductionStartSkip>> startSkips(@PathVariable Long orderId) {
        return Result.success(productionStartSkipService.list(orderId));
    }

    @Operation(summary = "审核通过开工跳过（全部通过后自动开工）")
    @PostMapping("/start-skip/{skipId}/approve")
    @SaCheckPermission("production:order:start:skip:approve")
    public Result<Boolean> approveStartSkip(
            @PathVariable Long skipId,
            @RequestBody(required = false) com.jjx.production.domain.dto.ProductionStartSkipDTO.Review input) {
        return Result.success(productionStartSkipService.approve(skipId, input));
    }

    @Operation(summary = "驳回开工跳过")
    @PostMapping("/start-skip/{skipId}/reject")
    @SaCheckPermission("production:order:start:skip:approve")
    public Result<Void> rejectStartSkip(
            @PathVariable Long skipId,
            @RequestBody(required = false) com.jjx.production.domain.dto.ProductionStartSkipDTO.Review input) {
        productionStartSkipService.reject(skipId, input);
        return Result.success(null);
    }

    @Operation(summary = "暂停生产工单")
    @PutMapping("/{orderId}/pause")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).PAUSED.getLabel()", action = LogActions.PROD_ORDER_PAUSE)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> pauseOrder(@PathVariable Long orderId) {
        boolean success = productionOrderService.pauseOrder(orderId);
        return Result.success(success);
    }

    @Operation(summary = "完成生产工单")
    @PutMapping("/{orderId}/complete")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).COMPLETED.getLabel()", detail = "#attachmentIds", action = LogActions.PROD_ORDER_COMPLETE)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> completeOrder(@PathVariable Long orderId,
                                         // 仅供 @Log SpEL 取值，业务方法无需使用
                                         @RequestParam(required = false) String attachmentIds) {
        boolean success = productionOrderService.completeOrder(orderId);
        return Result.success(success);
    }

    @Operation(summary = "重试完工入库（056：入库失败打标后重试，成功清除标记）")
    @PutMapping("/{orderId}/retry-inbound")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", action = LogActions.PROD_ORDER_RETRY_INBOUND)
    @SaCheckPermission("production:order:edit")
    public Result<Long> retryInbound(@PathVariable Long orderId) {
        return Result.success(productionOrderService.retryInbound(orderId));
    }

    @Operation(summary = "取消生产工单")
    @PutMapping("/{orderId}/cancel")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).CANCELLED.getLabel()", action = LogActions.PROD_ORDER_CANCEL)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> cancelOrder(@PathVariable Long orderId) {
        boolean success = productionOrderService.cancelOrder(orderId);
        return Result.success(success);
    }

    @Operation(summary = "关闭生产工单")
    @PutMapping("/{orderId}/close")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).CLOSED.getLabel()", action = LogActions.PROD_ORDER_CLOSE)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> closeOrder(@PathVariable Long orderId) {
        boolean success = productionOrderService.closeOrder(orderId);
        return Result.success(success);
    }

    @Operation(summary = "检查工单编码是否存在")
    @GetMapping("/check-code/{orderCode}")
    public Result<Boolean> checkOrderCodeExists(@PathVariable String orderCode) {
        boolean exists = productionOrderService.checkOrderCodeExists(orderCode);
        return Result.success(exists);
    }

    @Operation(summary = "根据产品ID查询生产工单")
    @GetMapping("/product/{productId}")
    public Result<List<ProductionOrderVO>> getOrdersByProductId(@PathVariable Long productId) {
        List<ProductionOrderVO> orderList = productionOrderService.getOrdersByProductId(productId);
        return Result.success(orderList);
    }

    @Operation(summary = "根据工艺路线ID查询生产工单")
    @GetMapping("/routing/{routingId}")
    public Result<List<ProductionOrderVO>> getOrdersByRoutingId(@PathVariable Long routingId) {
        List<ProductionOrderVO> orderList = productionOrderService.getOrdersByRoutingId(routingId);
        return Result.success(orderList);
    }

    @Operation(summary = "复制生产工单")
    @PostMapping("/copy")
    @Log(module = "生产工单管理", businessType = BusinessType.INSERT, bizType = "'production_order'", bizId = "#result.data", action = LogActions.PROD_ORDER_COPY)
    @SaCheckPermission("production:order:add")
    public Result<Long> copyOrder(@RequestParam Long sourceOrderId,
                                  @RequestParam String targetOrderCode,
                                  @RequestParam String targetOrderName) {
        Long newOrderId = productionOrderService.copyOrder(sourceOrderId, targetOrderCode, targetOrderName);
        return Result.success(newOrderId);
    }

    @Operation(summary = "导入生产工单数据")
    @PostMapping("/import")
    @Log(module = "生产工单管理", businessType = BusinessType.IMPORT, bizType = "'production_order'", bizId = "#importData[0].orderNo", action = LogActions.PROD_ORDER_IMPORT)
    @SaCheckPermission("production:order:add")
    public Result importOrderData(@RequestBody List<ProductionOrderCreateDTO> importData) {
        return productionOrderService.importOrderData(importData);
    }

    @Operation(summary = "导出生产工单数据(Excel)")
    @GetMapping("/export")
    @Log(module = "生产工单管理", businessType = BusinessType.EXPORT, bizType = "'production_order'", bizId = "'export'", action = LogActions.PROD_ORDER_EXPORT)
    @SaCheckPermission("production:order:export")
    public void exportOrderData(ProductionOrderQueryDTO queryDTO, jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        List<ProductionOrderVO> exportData = productionOrderService.exportOrderData(queryDTO);
        if (exportData == null || exportData.isEmpty()) {
            throw new com.jjx.common.exception.BusinessException("没有可导出的数据");
        }
        java.util.List<com.jjx.production.domain.vo.ProductionOrderExportVO> rows = new java.util.ArrayList<>();
        for (ProductionOrderVO vo : exportData) {
            com.jjx.production.domain.vo.ProductionOrderExportVO row = new com.jjx.production.domain.vo.ProductionOrderExportVO();
            row.setOrderNo(vo.getOrderNo());
            row.setOrderTypeDesc(vo.getOrderTypeDesc());
            row.setSalesOrderNo(vo.getSalesOrderNo());
            row.setProductCode(vo.getProductCode());
            row.setProductName(vo.getProductName());
            row.setProductSpec(vo.getProductSpec());
            row.setPlannedQuantity(vo.getPlannedQuantity());
            row.setCompletedQuantity(vo.getCompletedQuantity());
            row.setRemainingQuantity(vo.getRemainingQuantity());
            row.setCompletionPercentage(vo.getCompletionPercentage());
            row.setPlanStartDate(vo.getPlanStartDate());
            row.setPlanEndDate(vo.getPlanEndDate());
            row.setOrderStatusDesc(vo.getOrderStatusDesc());
            row.setApprovalStatusDesc(vo.getApprovalStatusDesc());
            row.setPriorityDesc(vo.getPriorityDesc());
            row.setDepartmentName(vo.getDepartmentName());
            row.setMaterialStatusDesc(vo.getMaterialStatusDesc());
            row.setRoutingName(vo.getRoutingName());
            row.setCreateBy(vo.getCreateBy());
            row.setCreateTime(vo.getCreateTime());
            row.setRemark(vo.getRemark());
            rows.add(row);
        }
        com.jjx.common.utils.ExcelUtils.export(response, rows, com.jjx.production.domain.vo.ProductionOrderExportVO.class, "生产订单");
    }


    @Operation(summary = "获取生产工单统计信息")
    @GetMapping("/statistics")
    public Result<OrderStatisticsVO> getOrderStatistics(ProductionOrderQueryDTO queryDTO) {
        return Result.success(productionOrderService.getOrderStatistics(queryDTO));
    }

    @Operation(summary = "获取排程甘特图数据")
    @SaCheckPermission("production:order:view")
    @GetMapping("/schedule/gantt")
    public Result<List<ProductionOrderVO>> getGanttData(
            @RequestParam(required = false) @Schema(description = "开始日期") String startDate,
            @RequestParam(required = false) @Schema(description = "结束日期") String endDate,
            @RequestParam(required = false) @Schema(description = "产品ID") Long productId,
            @RequestParam(required = false) @Schema(description = "订单类型") String orderType) {
        ProductionOrderQueryDTO queryDTO = new ProductionOrderQueryDTO();
        return Result.success(productionOrderService.queryOrderList(queryDTO));
    }

    @Operation(summary = "更新甘特图排期")
    @PutMapping("/schedule/gantt")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#dto.orderId", action = LogActions.PROD_ORDER_GANTT)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> updateGanttData(@RequestBody GanttUpdateDTO dto) {
        boolean success = productionOrderService.updateOrderPlanDate(dto.getOrderId(), dto.getPlanStartDate(), dto.getPlanEndDate());
        return Result.success(success);
    }

    @Data
    public static class GanttUpdateDTO {
        @Schema(description = "订单ID")
        @NotNull
        private Long orderId;
        @Schema(description = "订单类型")
        private String orderType;
        @Schema(description = "计划开始日期")
        private String planStartDate;
        @Schema(description = "计划结束日期")
        private String planEndDate;
        @Schema(description = "备注")
        private String remark;
    }

    @Operation(summary = "计划转工单前检查（作业规范版本唯一资料阻断，资源只提醒）")
    @SaCheckPermission("production:order:view")
    @GetMapping("/{planId}/plan-convert-precheck")
    public Result<ProductionPlanConvertCheckVO> precheckConvertPlan(@PathVariable Long planId) {
        return Result.success(productionOrderService.precheckConvertPlan(planId));
    }

    @Operation(summary = "计划转工单")
    @PostMapping("/convert-plan-to-work-orders")
    @Log(module = "生产工单管理", businessType = BusinessType.INSERT, bizType = "'production_order'", bizId = "#dto.planId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).PLANNED.getLabel()", action = LogActions.PROD_ORDER_PLAN_CONVERT)
    @SaCheckPermission("production:order:add")
    public Result<List<Long>> convertPlanToWorkOrders(@Validated @RequestBody ConvertPlanToWorkOrdersDTO dto) {
        List<Long> orderIds = productionOrderService.convertPlanToWorkOrders(dto);
        return Result.success(orderIds);
    }

    @Operation(summary = "更新订单状态")
    @PutMapping("/status")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#orderId", bizStatus = "T(com.jjx.production.enums.ProductionOrderStatusEnum).getByValue(#orderStatus)?.label", detail = "#attachmentIds", action = LogActions.PROD_ORDER_STATUS)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> updateOrderStatus(@RequestParam Long orderId,
                                              @RequestParam Integer orderStatus,
                                              @RequestParam(required = false) String remark,
                                              // 仅供 @Log SpEL 取值，业务方法无需使用
                                              @RequestParam(required = false) String attachmentIds) {
        boolean success = productionOrderService.updateOrderStatus(orderId, orderStatus, remark);
        return Result.success(success);
    }

    @Operation(summary = "批量更新订单状态")
    @PutMapping("/batch-status")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'production_order'", bizId = "#dto.orderIds[0]", action = LogActions.PROD_ORDER_BATCH_STATUS)
    @SaCheckPermission("production:order:edit")
    public Result<Boolean> batchUpdateOrderStatus(@RequestBody BatchStatusUpdateDTO dto) {
        boolean success = productionOrderService.batchUpdateOrderStatus(dto.getOrderIds(), dto.getOrderStatus(), dto.getRemark());
        return Result.success(success);
    }

    @Data
    public static class BatchStatusUpdateDTO {
        @Schema(description = "订单ID列表")
        @NotEmpty(message = "订单ID列表不能为空")
        private List<Long> orderIds;
        @Schema(description = "目标状态")
        @NotNull(message = "目标状态不能为空")
        private Integer orderStatus;
        @Schema(description = "备注")
        private String remark;
    }
}
