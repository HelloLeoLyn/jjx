package com.jjx.sales.controller;

import com.jjx.common.constant.LogActions;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.common.core.page.PageResult;
import com.jjx.sales.domain.dto.SampleOrderQueryDTO;
import com.jjx.framework.common.controller.BaseController;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.vo.SalesOrderProductVO;
import com.jjx.sales.domain.vo.SampleConvertCheckVO;
import com.jjx.sales.domain.vo.SampleSourceDocVO.InquirySummary;
import com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationSummary;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 样品单控制器
 * 独立于标准订单的样品单生命周期管理
 */
@Tag(name = "样品单管理")
@RestController
@RequestMapping("/sales/sample-order")
@RequiredArgsConstructor
public class SampleOrderController extends BaseController {

    private final ISampleOrderService sampleOrderService;
    private final com.jjx.sales.service.ISalesOrderProductService orderProductService;
    /** 附件双写收口 dev-20261014-028：证据入参由老字段 attachmentIds 改为引用 ID。 */
    private final com.jjx.system.mapper.SysAttachmentRefMapper attachmentRefMapper;

    @Operation(summary = "查询销售订单批量打样产品及进行中样品单")
    @SaCheckPermission(value = {"sales:sample:add", "sales:order:view"}, mode = SaMode.AND)
    @GetMapping("/from-order/{sourceOrderId}")
    public Result<com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO> fromOrderOptions(@PathVariable Long sourceOrderId) {
        return Result.success(sampleOrderService.getSalesOrderSampleOptions(sourceOrderId));
    }

    @Operation(summary = "从销售订单批量创建样品单，整批成功或回滚")
    @SaCheckPermission(value = {"sales:sample:add", "sales:order:view"}, mode = SaMode.AND)
    @Log(module = "样品单管理", businessType = BusinessType.INSERT,
            bizType = "'sales_order'", bizId = "#sourceOrderId", detail = "'销售订单批量发起打样'", action = LogActions.SAMPLE_CREATE)
    @PostMapping("/from-order/{sourceOrderId}")
    public Result<List<SalesOrder>> batchFromOrder(@PathVariable Long sourceOrderId,
            @Valid @RequestBody com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO dto) {
        return Result.success(sampleOrderService.createBatchFromSalesOrder(sourceOrderId, dto));
    }

    /**
     * 证据入参收口（双写收口 dev-20261014-028）：拒绝老字段（附件 file id），
     * 只收附件引用 ID（sys_attachment_ref.id）并校验归属本样品单。
     */
    private void guardEvidence(Long orderId, String attachmentIds, List<Long> attachmentRefIds) {
        com.jjx.system.utils.AttachmentRefUtils.rejectLegacyField(attachmentIds, "请使用附件引用 ID 提交样品单资料");
        com.jjx.system.utils.AttachmentRefUtils.assertRefsBelong(attachmentRefMapper, attachmentRefIds,
                "sample", orderId, "附件引用不属于当前样品单");
    }

    /**
     * 随单附件入参校验（dev-20261017-002，与报价侧 065 同口径）：缺 attachmentId / documentType 直接拒绝保存。
     */
    private void validateAttachments(
            List<com.jjx.sales.domain.dto.SampleOrderCreateDTO.SampleAttachmentDTO> attachments) {
        if (attachments == null) {
            return;
        }
        for (int i = 0; i < attachments.size(); i++) {
            com.jjx.sales.domain.dto.SampleOrderCreateDTO.SampleAttachmentDTO attachment = attachments.get(i);
            String path = "attachments[" + i + "]";
            if (attachment == null) {
                throw new com.jjx.common.exception.BusinessException(
                        path + " 不能为空，必须提供 attachmentId 和 documentType");
            }
            if (attachment.getAttachmentId() == null) {
                throw new com.jjx.common.exception.BusinessException(path + ".attachmentId 不能为空");
            }
            if (attachment.getDocumentType() == null || attachment.getDocumentType().isBlank()) {
                throw new com.jjx.common.exception.BusinessException(path + ".documentType 不能为空");
            }
        }
    }

    @Operation(summary = "新增样品单（直接选客户+产品明细，报价单可选）")
    @Log(module = "样品单管理", businessType = BusinessType.INSERT, bizType = "'sample'", bizId = "#result.data.orderId", traceId = "#result.data.traceId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CREATED.getLabel()", action = LogActions.SAMPLE_CREATE)
    @SaCheckPermission("sales:sample:add")
    @PostMapping
    public Result<SalesOrder> create(@Valid @RequestBody com.jjx.sales.domain.dto.SampleOrderCreateDTO dto) {
        validateAttachments(dto.getAttachments());
        return Result.success(sampleOrderService.createSample(dto));
    }

    @Operation(summary = "更新样品单（驳回后编辑：仅样品需求已创建状态可编辑，明细全量替换）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", traceId = "#result.data.traceId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CREATED.getLabel()", detail = "#result.data.detailMessage", action = LogActions.SAMPLE_EDIT)
    @SaCheckPermission("sales:sample:edit")
    @PutMapping("/{orderId}")
    public Result<SalesOrder> update(@PathVariable Long orderId,
                                     @Valid @RequestBody com.jjx.sales.domain.dto.SampleOrderUpdateDTO dto) {
        validateAttachments(dto.getAttachments());
        return Result.success(sampleOrderService.updateSampleOrder(orderId, dto));
    }

    @Operation(summary = "从报价单创建样品单")
    @Log(module = "样品单管理", businessType = BusinessType.INSERT, bizType = "'sample'", bizId = "#result.data.orderId", traceId = "#result.data.traceId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CREATED.getLabel()", action = LogActions.SAMPLE_FROM_QUOTATION)
    @SaCheckPermission("sales:sample:add")
    @PostMapping("/create-from-quotation/{quotationId}")
    public Result<SalesOrder> createFromQuotation(
            @PathVariable Long quotationId,
            @RequestParam(required = false) Integer sampleQty,
            @RequestParam(required = false) String remark,
            @RequestParam(required = false) String deliveryDate,
            @RequestParam(required = false) String contactPerson,
            @RequestParam(required = false) String contactPhone,
            @RequestParam(required = false) String techRequirement) {
        return Result.success(sampleOrderService.createFromQuotation(
                quotationId, sampleQty, remark, deliveryDate, contactPerson, contactPhone, techRequirement));
    }

    @Operation(summary = "多产品报价拆分创建样品单")
    @SaCheckPermission("sales:sample:add")
    @PostMapping("/create-split-from-quotation/{quotationId}")
    public Result<List<SalesOrder>> createSplitFromQuotation(
            @PathVariable Long quotationId,
            @RequestParam(required = false) Integer sampleQty,
            @RequestParam(required = false) String remark,
            @RequestParam(required = false) String deliveryDate,
            @RequestParam(required = false) String contactPerson,
            @RequestParam(required = false) String contactPhone,
            @RequestParam(required = false) String techRequirement) {
        return Result.success(sampleOrderService.createSplitFromQuotation(
                quotationId, sampleQty, remark, deliveryDate, contactPerson, contactPhone, techRequirement));
    }

    @Operation(summary = "复制样品单（仅已完成/已取消终态单，一键生成新草稿单）")
    @Log(module = "样品单管理", businessType = BusinessType.INSERT, bizType = "'sample'", bizId = "#result.data.orderId", traceId = "#result.data.traceId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CREATED.getLabel()", action = LogActions.SAMPLE_COPY)
    @SaCheckPermission("sales:sample:add")
    @PostMapping("/copy/{orderId}")
    public Result<SalesOrder> copy(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.copySampleOrder(orderId));
    }

    @Operation(summary = "样品单详情（含明细）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/{orderId}")
    public Result<SalesOrder> getInfo(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.selectById(orderId));
    }

    @Operation(summary = "样品单明细（转量产标准化窗口用）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/products/{orderId}")
    public Result<java.util.List<SalesOrderProductVO>> getProducts(@PathVariable Long orderId) {
        return Result.success(orderProductService.getListByOrderId(orderId));
    }

    @Operation(summary = "转量产就绪检查（产品/BOM/工艺路线/菲林清单）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/convert-check/{orderId}")
    public Result<SampleConvertCheckVO> convertCheck(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.checkConvertReady(orderId));
    }

    /**
     * 打样工作台「来源单据」报价单摘要（任务1438 / dev-20260905-004）
     * 工程角色无 sales:quotation:view：按样品单关联的 quotation_id 收敛，服务端剔除价格/金额/销售/审批敏感字段；
     * 无来源报价单返回 data=null（前端隐藏查看入口）。
     */
    @Operation(summary = "打样工作台-来源报价单摘要（按样品单收敛，无价格）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/{orderId}/source-quotation")
    public Result<QuotationSummary> sourceQuotationSummary(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.getSourceQuotationSummary(orderId));
    }

    /**
     * 打样工作台「来源单据」询价单摘要（任务1438 / dev-20260905-004）
     * 经 样品单.quotation_id → 询价单(converted_quotation_id) 反查收敛，服务端剔除单价/联系人电话/销售负责人；
     * 无来源询价单返回 data=null（前端隐藏查看入口）。
     */
    @Operation(summary = "打样工作台-来源询价单摘要（按样品单收敛，无敏感数据）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/{orderId}/source-inquiry")
    public Result<InquirySummary> sourceInquirySummary(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.getSourceInquirySummary(orderId));
    }

    @Operation(summary = "样品单列表")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/list")
    public Result<List<SalesOrder>> list(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) Integer sampleStatus,
            @RequestParam(required = false) Long salesPersonId,
            @RequestParam(required = false) Boolean hasAcceptor,
            // dev-20261011-026：作业规范页「样品需求单」按产品只读过滤
            @RequestParam(required = false) Long productId) {
        return Result.success(sampleOrderService.selectSampleList(customerId, sampleStatus, salesPersonId, hasAcceptor, productId));
    }

    @Operation(summary = "样品单分页列表")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/page")
    public Result<PageResult<SalesOrder>> page(SampleOrderQueryDTO queryDTO) {
        return Result.success(sampleOrderService.pageSampleOrders(queryDTO));
    }

    @Operation(summary = "印刷工序历史输入联想（1225：印刷名称/色号/油墨）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/process/history")
    public Result<java.util.Map<String, java.util.List<String>>> processHistory() {
        return Result.success(sampleOrderService.processHistory());
    }

    @Operation(summary = "色号联想（2026-09-04：空输入=常用TOP10，有输入=字典模糊搜）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/process/color-suggest")
    public Result<java.util.List<String>> suggestColors(@RequestParam(required = false) String keyword,
                                                        @RequestParam(required = false) Integer limit) {
        return Result.success(sampleOrderService.suggestColors(keyword, limit));
    }

    @Operation(summary = "油墨联想（2026-09-04：空输入=常用TOP10，有输入=INK物料+历史模糊搜）")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/process/ink-suggest")
    public Result<java.util.List<java.util.Map<String, Object>>> suggestInks(@RequestParam(required = false) String keyword,
                                                                             @RequestParam(required = false) Integer limit) {
        return Result.success(sampleOrderService.suggestInks(keyword, limit));
    }

    @Operation(summary = "样品单申请打样")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).REQUEST.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_SUBMIT)
    @SaCheckPermission("sales:sample:edit")
    @PutMapping("/submit-request/{orderId}")
    public Result<SalesOrder> submitRequest(@PathVariable Long orderId,
                                           @RequestParam(required = false) String attachmentIds,
                                           @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.submitRequest(orderId));
    }

    @Operation(summary = "样品单审核通过（进入工程打样）")
    @Log(module = "样品单管理", businessType = BusinessType.APPROVE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).ENGINEERING.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_APPROVE)
    @SaCheckPermission("sales:sample:approve")
    @PutMapping("/approve/{orderId}")
    public Result<SalesOrder> approve(@PathVariable Long orderId,
                                      @RequestParam(required = false) String remark,
                                      @RequestParam(required = false) String attachmentIds,
                                      @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.approveReview(orderId, remark, attachmentRefIds));
    }

    @Operation(summary = "样品单审核驳回")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).REJECTED.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_REJECT)
    @SaCheckPermission("sales:sample:approve")
    @PutMapping("/reject-review/{orderId}")
    public Result<SalesOrder> rejectReview(@PathVariable Long orderId,
                                           @RequestParam(required = false) String remark,
                                           @RequestParam(required = false) String attachmentIds,
                                           @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.rejectReview(orderId, remark, attachmentRefIds));
    }

    @Operation(summary = "工程接单（记录工程备注）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).ENGINEERING.getLabel()", action = LogActions.SAMPLE_ENG_START)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/start-engineering/{orderId}")
    public Result<SalesOrder> startEngineering(@PathVariable Long orderId,
                                               @RequestParam(required = false) String engineeringNote) {
        return Result.success(sampleOrderService.startEngineering(orderId, engineeringNote));
    }

    @Operation(summary = "工程标记样品完成（待送样）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).SAMPLE_READY.getLabel()", action = LogActions.SAMPLE_ENG_READY)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/mark-ready/{orderId}")
    public Result<SalesOrder> markReady(@PathVariable Long orderId,
                                        @RequestParam(required = false) Integer sampleQty) {
        return Result.success(sampleOrderService.markSampleReady(orderId, sampleQty));
    }

    @Operation(summary = "销售送样登记")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).SAMPLE_SENT.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_SEND)
    @SaCheckPermission("sales:sample:deliver")
    @PutMapping("/send-sample/{orderId}")
    public Result<SalesOrder> sendSample(@PathVariable Long orderId,
                                         @RequestParam(required = false) String trackingNo,
                                         // 双写收口 dev-20261014-028：老字段仅保留以拒绝，非空即报错
                                         @RequestParam(required = false) String attachmentIds,
                                         @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.sendSample(orderId, trackingNo));
    }

    @Operation(summary = "客户确认样品OK")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CONFIRMED.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_CONFIRM)
    @SaCheckPermission("sales:sample:confirm")
    @PutMapping("/confirm/{orderId}")
    public Result<SalesOrder> confirm(@PathVariable Long orderId,
                                      @RequestParam(required = false) String clientName,
                                      // 双写收口 dev-20261014-028：老字段仅保留以拒绝，非空即报错
                                      @RequestParam(required = false) String attachmentIds,
                                      @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.confirmSample(orderId, clientName));
    }

    @Operation(summary = "客户退回样品（多轮迭代）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).REJECTED.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_CUSTOMER_REJECT)
    @SaCheckPermission("sales:sample:confirm")
    @PutMapping("/reject-sample/{orderId}")
    public Result<SalesOrder> rejectSample(@PathVariable Long orderId,
                                           @RequestParam(required = false) String rejectReason,
                                           // 双写收口 dev-20261014-028：老字段仅保留以拒绝，非空即报错
                                           @RequestParam(required = false) String attachmentIds,
                                           @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.rejectSample(orderId, rejectReason, attachmentRefIds));
    }

    @Operation(summary = "样品转量产（生成标准订单，可传产品标准化items）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).TRANSFERRED.getLabel()", action = LogActions.SAMPLE_TO_PRODUCTION)
    @SaCheckPermission("sales:sample:convert")
    @PutMapping("/convert-to-production/{orderId}")
    public Result<SalesOrder> convertToProduction(@PathVariable Long orderId,
            @RequestBody(required = false) java.util.List<com.jjx.sales.domain.dto.SampleConvertItemDTO> items,
            @RequestParam(required = false) String paymentTerms,
            @RequestParam(required = false) String deliveryTerms,
            @RequestParam(required = false) String deliveryAddress,
            @RequestParam(required = false) String contactPerson,
            @RequestParam(required = false) String contactPhone) {
        com.jjx.sales.domain.dto.SampleConvertExtrasDTO extras = null;
        if ((paymentTerms != null && !paymentTerms.isEmpty())
                || (deliveryTerms != null && !deliveryTerms.isEmpty())
                || (deliveryAddress != null && !deliveryAddress.isEmpty())
                || (contactPerson != null && !contactPerson.isEmpty())
                || (contactPhone != null && !contactPhone.isEmpty())) {
            extras = new com.jjx.sales.domain.dto.SampleConvertExtrasDTO();
            extras.setPaymentTerms(paymentTerms);
            extras.setDeliveryTerms(deliveryTerms);
            extras.setDeliveryAddress(deliveryAddress);
            extras.setContactPerson(contactPerson);
            extras.setContactPhone(contactPhone);
        }
        return Result.success(sampleOrderService.convertToProduction(orderId, items, extras));
    }

    /**
     * 样品转量产（2026-09-07 复用标准订单新增表单：预填样品数据，可改数量/单价）
     */
    @Operation(summary = "样品转量产（复用标准订单新增）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).TRANSFERRED.getLabel()", action = LogActions.SAMPLE_TO_PRODUCTION)
    @SaCheckPermission("sales:sample:convert")
    @PostMapping("/{orderId}/convert")
    public Result<SalesOrder> convertSample(@PathVariable Long orderId,
            @RequestBody(required = false) com.jjx.sales.domain.dto.SalesOrderAddDTO dto) {
        return Result.success(sampleOrderService.convertSampleToProduction(orderId, dto));
    }

    /**
     * 样品单作废
     */
    @Operation(summary = "样品单作废")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CANCELLED.getLabel()", action = LogActions.SAMPLE_CANCEL)
    @SaCheckPermission("sales:sample:edit")
    @PutMapping("/cancel/{orderId}")
    public Result<SalesOrder> cancel(@PathVariable Long orderId,
                                     @RequestParam(required = false) String cancelReason) {
        return Result.success(sampleOrderService.cancelSample(orderId, cancelReason));
    }

    /**
     * 退回后重新打样（REJECTED → ENGINEERING）
     */
    @Operation(summary = "退回后重新打样")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).ENGINEERING.getLabel()", action = LogActions.SAMPLE_ENG_RESTART)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/restart-engineering/{orderId}")
    public Result<SalesOrder> restartEngineering(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.restartEngineering(orderId));
    }

    /**
     * 工程接单确认
     */
    @Operation(summary = "工程接单确认")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).ENGINEERING.getLabel()", action = LogActions.SAMPLE_ENG_ACCEPT)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/accept-engineering/{orderId}")
    public Result<SalesOrder> acceptEngineering(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.acceptEngineering(orderId));
    }

    /**
     * 派单给工程人员（dev-20261207-020）：不改主状态，只登记被派人/派单人/时间，可改派。
     */
    @Operation(summary = "派单给工程人员")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", action = LogActions.SAMPLE_ENG_START)
    @SaCheckPermission("sales:sample:dispatch")
    @PutMapping("/dispatch/{orderId}")
    public Result<SalesOrder> dispatchEngineering(@PathVariable Long orderId,
                                                  @RequestParam Long toUserId,
                                                  @RequestParam(required = false) String toName) {
        return Result.success(sampleOrderService.dispatchEngineering(orderId, toUserId, toName));
    }

    /**
     * 撤回派单：清空被派人，不影响接单与打样状态。
     */
    @Operation(summary = "撤回派单")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", action = LogActions.SAMPLE_ENG_START)
    @SaCheckPermission("sales:sample:dispatch")
    @PutMapping("/dispatch-cancel/{orderId}")
    public Result<SalesOrder> cancelDispatch(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.cancelDispatch(orderId));
    }

    /**
     * 变更需求发起门禁：供变更需求建单接口复用，非被派人（且非派单方）拒绝。
     */
    @Operation(summary = "校验当前用户可发起变更需求")
    @SaCheckPermission("engineering:change:add")
    @GetMapping("/change-permission/{orderId}")
    public Result<Void> checkChangePermission(@PathVariable Long orderId) {
        sampleOrderService.requireDispatchedForChange(orderId);
        return Result.success();
    }

    /**
     * 工程拒单
     */
    @Operation(summary = "工程拒单")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).REQUEST.getLabel()", detail = "#attachmentIds", action = LogActions.SAMPLE_ENG_REJECT)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/reject-engineering/{orderId}")
    public Result<SalesOrder> rejectEngineering(@PathVariable Long orderId,
                                                @RequestParam String rejectReason,
                                                @RequestParam(required = false) String attachmentIds,
                                                @RequestParam(required = false) List<Long> attachmentRefIds) {
        guardEvidence(orderId, attachmentIds, attachmentRefIds);
        return Result.success(sampleOrderService.rejectEngineering(orderId, rejectReason));
    }

    /**
     * 更新打样当前工序
     */
    @Operation(summary = "更新打样当前工序（材料JSON走body，避免长URL，8-03改DTO）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizId = "#orderId", action = LogActions.SAMPLE_PROCESS_UPDATE)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/update-process/{orderId}")
    public Result<SalesOrder> updateProcess(@PathVariable Long orderId,
                                            @RequestBody(required = false) com.jjx.sales.dto.save.SampleProcessDTO dto) {
        return Result.success(sampleOrderService.updateSampleProcess(orderId,
                dto != null ? dto.getProcess() : null,
                dto != null ? dto.getMaterials() : null,
                dto != null ? dto.getProcessNote() : null,
                dto != null ? dto.getDurationMinutes() : null));
    }

    /**
     * 保存打样工序计划（方案A：多选作业项目形成计划，整单覆盖当前轮次）
     */
    @Operation(summary = "保存打样工序计划（多选作业项目，整单覆盖当前轮次）")
    // @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", action = LogActions.SAMPLE_PROCESS_PLAN)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/processes/{orderId}/plan")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleProcess>> saveProcessPlan(
            @PathVariable Long orderId,
            @RequestBody com.jjx.sales.dto.save.SampleProcessPlanDTO dto) {
        return Result.success(sampleOrderService.saveProcessPlan(orderId, dto));
    }

    /** 统一保存入口：旧服务版本不识别此路由时拒绝请求，避免按旧计划覆盖语义处理备注单改。 */
    @Operation(summary = "保存打样方案（工序、印刷、BOM及工程备注同一事务）")
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/processes/{orderId}/scheme")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleProcess>> saveScheme(
            @PathVariable Long orderId,
            @RequestBody com.jjx.sales.dto.save.SampleProcessPlanDTO dto) {
        return Result.success(sampleOrderService.saveProcessPlan(orderId, dto));
    }


    /**
     * 推进打样工序状态（开始/完成）
     */
    @Operation(summary = "推进打样工序状态（开始/完成，可带耗时/说明/材料）")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizId = "#orderId", action = LogActions.SAMPLE_PROCESS_ITEM_STATUS)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/processes/{orderId}/item/{processId}/status")
    public Result<com.jjx.sales.domain.entity.SalesSampleProcess> updateProcessItemStatus(
            @PathVariable Long orderId,
            @PathVariable Long processId,
            @RequestBody(required = false) com.jjx.sales.dto.save.SampleProcessItemStatusDTO dto) {
        return Result.success(sampleOrderService.updateProcessItemStatus(orderId, processId,
                dto != null ? dto : new com.jjx.sales.dto.save.SampleProcessItemStatusDTO()));
    }

    /**
     * 查询打样工序历史
     */
    @Operation(summary = "查询打样工序历史（可传 roundNo 按轮次过滤，DEV-500）")
    @GetMapping("/processes/{orderId}")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleProcess>> listProcesses(
            @PathVariable Long orderId,
            @RequestParam(required = false) Integer roundNo) {
        return Result.success(sampleOrderService.listSampleProcesses(orderId, roundNo));
    }

    /**
     * 打样工作台「复制打样方案 → 成品方案」只读带出（dev-20261012-012）
     */
    @Operation(summary = "打样工作台·成品方案只读带出（已批准现行 BOM+工艺路线）")
    @GetMapping("/{orderId}/product-plan")
    public Result<com.jjx.sales.domain.vo.SampleProductPlanVO> productPlan(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.getProductPlan(orderId));
    }

    @Operation(summary = "已发料领料成本合计及批次明细")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/{orderId}/pick-cost")
    public Result<ISampleOrderService.PickCostSummary> pickCost(@PathVariable Long orderId,
            @RequestParam(required = false) Integer roundNo) {
        return Result.success(sampleOrderService.getPickCostSummary(orderId, roundNo));
    }

    @Operation(summary = "按领料重算打样成本")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizId = "#orderId", action = LogActions.SAMPLE_COST)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/{orderId}/pick-cost/recalculate")
    public Result<ISampleOrderService.PickCostSummary> recalculatePickCost(@PathVariable Long orderId,
            @RequestParam(required = false) Integer roundNo) {
        return Result.success(sampleOrderService.recalculatePickCost(orderId, roundNo));
    }

    @Operation(summary = "打样汇总（总工时+材料成本估算）")
    @GetMapping("/summary/{orderId}")
    public Result<java.util.Map<String, Object>> summary(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.getSampleSummary(orderId));
    }

    /**
     * 查询打样BOM物料清单
     */
    @Operation(summary = "查询打样BOM物料清单")
    @GetMapping("/bom/{orderId}")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleBom>> listBom(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.listSampleBom(orderId));
    }

    /**
     * 保存打样BOM物料清单
     */
    @Operation(summary = "保存打样BOM物料清单")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizId = "#orderId", action = LogActions.SAMPLE_BOM_SAVE)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/bom/{orderId}")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleBom>> saveBom(@PathVariable Long orderId,
                                                                            @RequestParam(required = false) Integer roundNo,
                                                                            @RequestBody List<com.jjx.sales.domain.entity.SalesSampleBom> items) {
        return Result.success(sampleOrderService.saveSampleBom(orderId, roundNo, items));
    }

    /**
     * 删除单条打样BOM
     */
    @Operation(summary = "删除单条打样BOM")
    @DeleteMapping("/bom/{bomId}")
    public Result<Boolean> deleteBomItem(@PathVariable Long bomId) {
        return Result.success(sampleOrderService.deleteSampleBomItem(bomId));
    }

    /**
     * 录入打样成本/工时
     */
    @Operation(summary = "录入打样成本/工时")
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizId = "#orderId", action = LogActions.SAMPLE_COST)
    @SaCheckPermission(value = {"sales:sample:engineering", "engineering:sample:workbench"}, mode = SaMode.OR)
    @PutMapping("/record-cost/{orderId}")
    public Result<SalesOrder> recordCost(@PathVariable Long orderId,
                                         @RequestParam(required = false) java.math.BigDecimal cost,
                                         @RequestParam(required = false) java.math.BigDecimal workHours) {
        return Result.success(sampleOrderService.recordSampleCost(orderId, cost, workHours));
    }

    /**
     * 查询打样轮次快照列表
     */
    @Operation(summary = "产品资料转移（DEV-505：建档产品/BOM/工艺路线，状态初始化，事件通知+派任务）")
    @Deprecated // 2026-08-10 DEV-764：资料转移统一入口已改为 /sample/transfer/*（轻量版弹窗+对照版），此接口保留兼容，二期移除
    @Log(module = "样品单管理", businessType = BusinessType.UPDATE, bizType = "'sample'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SampleOrderStatusEnum).CONFIRMED.getLabel()", action = LogActions.SAMPLE_TRANSFER)
    @SaCheckPermission("sales:sample:convert")
    @PostMapping("/transfer/{orderId}")
    public Result<java.util.Map<String, Object>> transfer(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.transferMaterials(orderId));
    }

    @Operation(summary = "查询打样轮次快照")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/rounds/{orderId}")
    public Result<List<com.jjx.sales.domain.entity.SalesSampleRound>> rounds(@PathVariable Long orderId) {
        return Result.success(sampleOrderService.listSampleRounds(orderId));
    }

    @Operation(summary = "获取样品单状态选项")
    @SaCheckPermission(value = {"sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    @GetMapping("/status-options")
    public Result<List<Map<String, Object>>> getStatusOptions() {
        List<Map<String, Object>> options = new ArrayList<>();
        for (SampleOrderStatusEnum status : SampleOrderStatusEnum.values()) {
            Map<String, Object> item = new HashMap<>();
            item.put("value", status.getValue());
            item.put("label", status.getLabel());
            item.put("description", status.getDescription());
            item.put("terminal", status.isTerminal());
            options.add(item);
        }
        return Result.success(options);
    }
}
