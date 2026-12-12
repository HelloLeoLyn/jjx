package com.jjx.product.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.core.result.Result;
import com.jjx.product.domain.dto.ProductWorkSpecDTO;
import com.jjx.product.domain.dto.ProductWorkSpecDraftDTO;
import com.jjx.product.domain.dto.PrintSpecRemarksDTO;
import com.jjx.product.domain.dto.ColorCheckDTO;
import com.jjx.product.service.ProductWorkSpecService;
import com.jjx.product.service.ProductWorkSpecChangeService;
import com.jjx.common.core.page.PageResult;
import com.jjx.trace.domain.vo.UnifiedTraceEventVO;
import com.jjx.trace.service.TraceService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/product/{productId}/work-spec")
@RequiredArgsConstructor
public class ProductWorkSpecController {
    private final ProductWorkSpecService service;
    private final ProductWorkSpecChangeService changes;
    private final TraceService traceService;
    private final com.jjx.product.query.ScreenFrameLocationQuery frameLocations;
    private final com.jjx.engineering.image.EngineeringImageService images;
    private final com.fasterxml.jackson.databind.ObjectMapper json;

    @GetMapping("/frame-locations")
    @SaCheckLogin
    public Result<java.util.Map<String, String>> frameLocations(@PathVariable Long productId,
            @RequestParam String frameNos) {
        java.util.List<String> numbers = java.util.Arrays.stream(frameNos.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).distinct().toList();
        if (numbers.size() > 100) throw new com.jjx.common.exception.BusinessException("网框数量超出打印上限");
        return Result.success(frameLocations.locations(numbers));
    }

    /** 只读预检：不持久化、不改 BOM。 */
    @PostMapping("/project-materials/check")
    @SaCheckLogin
    public Result<ObjectNode> checkProjectMaterials(@PathVariable Long productId,
            @Validated @RequestBody ProductWorkSpecDTO dto) {
        return Result.success(service.checkProjectMaterialsInput(productId, dto));
    }

    /** 打印确认只写审计流水；定版确认还要求制定负责人。 */
    @PostMapping("/project-materials/acknowledge")
    @SaCheckLogin
    public Result<ObjectNode> acknowledgeProjectMaterials(@PathVariable Long productId,
            @Validated @RequestBody MaterialAcknowledgement dto) {
        return Result.success(service.acknowledgeProjectMaterials(productId, dto.revision(), dto.token(), dto.action()));
    }
    public record MaterialAcknowledgement(@NotBlank String revision, @NotBlank String token, @NotBlank String action) {}

    @GetMapping("/change-sources")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> changeSources(@PathVariable Long productId, @RequestParam(required = false) Long before) {
        return Result.success(changes.list(productId, before));
    }

    @GetMapping
    @SaCheckLogin
    public Result<ObjectNode> get(@PathVariable Long productId) { return Result.success(service.get(productId)); }

    @PutMapping("/print-remarks")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> savePrintRemarks(@PathVariable Long productId, @Validated @RequestBody PrintSpecRemarksDTO dto) {
        return Result.success(service.savePrintRemarks(productId, dto));
    }

    @GetMapping("/print-remarks/history")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> printRemarksHistory(@PathVariable Long productId, @RequestParam(required = false) Long before) {
        return Result.success(service.printRemarksHistory(productId, before));
    }

    @PutMapping("/color-check")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> saveColorCheck(@PathVariable Long productId, @Validated @RequestBody ColorCheckDTO dto) {
        return Result.success(service.saveColorCheck(productId, dto));
    }

    @PutMapping("/customer-print")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> saveCustomerPrint(@PathVariable Long productId, @Validated @RequestBody CustomerPrintDTO dto) {
        return Result.success(service.saveCustomerPrint(productId, dto.revision(), dto.attachmentIds()));
    }
    public record CustomerPrintDTO(@NotBlank String revision, @Size(max = 1000) java.util.List<Long> attachmentIds) {}

    /**
     * 工程图片页就地改附件元数据（任务码 dev-20261211-022）：只改当前草稿清单中该附件的资料类型/打印标记。
     * /attachments/print 供「是否打印」切换（body { attachmentId, print }）；/attachments/meta 可同时带 documentType。
     */
    @PutMapping({"/attachments/meta", "/attachments/print"})
    @SaCheckPermission(value = {"engineering:spec:edit", "engineering:drawing:edit"}, mode = SaMode.OR)
    public Result<ObjectNode> saveAttachmentMeta(@PathVariable Long productId, @Validated @RequestBody AttachmentMetaDTO dto) {
        ObjectNode data = service.saveImageAttachmentMeta(productId, dto.attachmentId(), dto.documentType(), dto.print());
        // 单项保存顺带返回工程图片页签检查项（dev-20261212-005）：前端局部替换，不跑全量 precheck。
        data.set("atlasChecks", json.valueToTree(images.atlasChecks(productId)));
        return Result.success(data);
    }
    public record AttachmentMetaDTO(@NotNull Long attachmentId, @Size(max = 100) String documentType, Boolean print) {}

    @PutMapping
    @SaCheckPermission("engineering:spec:edit")
    @Log(module = "产品作业规范", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#productId")
    public Result<ObjectNode> save(@PathVariable Long productId, @Validated @RequestBody ProductWorkSpecDTO dto) {
        return Result.success(service.save(productId, dto));
    }

    @PutMapping("/draft")
    @SaCheckPermission(value = {"engineering:spec:edit", "engineering:drawing:edit"}, mode = SaMode.OR)
    public Result<ObjectNode> saveDraft(@PathVariable Long productId, @Validated @RequestBody ProductWorkSpecDraftDTO dto) {
        return Result.success(service.saveDraft(productId, dto));
    }
    @PostMapping("/claim")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> claim(@PathVariable Long productId) { return Result.success(service.claim(productId)); }

    @PostMapping("/transfer")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> transfer(@PathVariable Long productId, @Validated @RequestBody ProductWorkSpecDraftDTO dto) {
        return Result.success(service.transfer(productId, dto));
    }

    @PostMapping("/draft/from-version")
    @SaCheckPermission("engineering:spec:edit")
    public Result<ObjectNode> upgradeDraft(@PathVariable Long productId, @Validated @RequestBody ProductWorkSpecDraftDTO dto) {
        return Result.success(service.upgradeDraft(productId, dto));
    }

    /** 放弃草稿：只删 DRAFT 版本行，已发布版本不动（dev-20261210-003）。 */
    @DeleteMapping("/draft")
    @SaCheckPermission("engineering:spec:edit")
    public Result<Void> discardDraft(@PathVariable Long productId) {
        service.discardDraft(productId);
        return Result.success();
    }
    @GetMapping("/responsible-users")
    @SaCheckPermission("engineering:spec:edit")
    public Result<java.util.List<java.util.Map<String,Object>>> responsibleUsers() { return Result.success(service.responsibleUsers()); }
    /**
     * @deprecated 规范操作记录统一走 /api/trace/events + scope=work_spec；这里只转调同一查询，
     * 不再保留 ProductWorkSpecMapper.draftHistory 第二口径。保留入口仅为兼容旧客户端。
     */
    @Deprecated
    @GetMapping("/history")
    @SaCheckPermission(value={"product:spec:view","engineering:spec:view"},mode=cn.dev33.satoken.annotation.SaMode.OR)
    public Result<PageResult<UnifiedTraceEventVO>> history(@PathVariable Long productId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(traceService.getEventsByBiz("product", productId,
                TraceService.SCOPE_WORK_SPEC, pageNum, pageSize));
    }

    @PostMapping("/confirm")
    @SaCheckPermission("product:status:approve")
    @Log(module = "产品作业规范确认", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#productId")
    public Result<ObjectNode> confirm(@PathVariable Long productId, @Validated @RequestBody Confirmation dto) {
        return Result.success(service.confirm(productId, dto.revision(), dto.sourceRevision()));
    }
    public record Confirmation(@NotBlank String revision, @NotBlank String sourceRevision) { }
}
