package com.jjx.production.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.service.ManufacturingRequirementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import com.jjx.production.domain.dto.RequirementConfirmRequest;
import com.jjx.production.domain.dto.RequirementExecutionRequest;
import com.jjx.production.service.impl.ManufacturingRequirementConfirmationService;
import com.jjx.production.service.impl.ManufacturingRequirementExecutionService;
import com.jjx.production.domain.model.ManufacturingRequirementState;
import com.jjx.production.enums.ManufacturingRequirementEnums.DocumentType;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 多层制造需求只读试算（dev-20261111-006）。
 *
 * <p>复用既有查看权限，不新增权限点。preview保持只读；confirm仅在审批后的三表迁移安装齐全时开放。
 * 请求中的库存/在途等字段一律不可信，供给由服务端读取。</p>
 */
@RestController
@RequestMapping("/production/requirement")
@RequiredArgsConstructor
@Tag(name = "多层制造需求试算")
public class ManufacturingRequirementController {

    private final ManufacturingRequirementService manufacturingRequirementService;
    private final ManufacturingRequirementConfirmationService confirmations;
    private final ManufacturingRequirementExecutionService executions;

    @Operation(summary = "多层净需求只读试算")
    @PostMapping("/preview")
    @SaCheckPermission(value = {"production:order:view", "inventory:alert:view"}, mode = SaMode.OR)
    public Result<RequirementSummaryVO> preview(@Validated @RequestBody RequirementPreviewRequest request) {
        return Result.success(manufacturingRequirementService.preview(request));
    }
    @PostMapping("/confirm")
    @SaCheckPermission("production:order:add")
    public Result<ManufacturingRequirementConfirmationService.Detail> confirm(@Validated @RequestBody RequirementConfirmRequest request) {
        return Result.success(confirmations.confirm(request));
    }
    @GetMapping
    @SaCheckPermission("production:order:view")
    public Result<java.util.List<ManufacturingRequirementState.Request>> list() { return Result.success(confirmations.recent()); }
    @GetMapping("/{id}")
    @SaCheckPermission("production:order:view")
    public Result<ManufacturingRequirementConfirmationService.Detail> detail(@PathVariable Long id) { return Result.success(confirmations.detail(id)); }
    @PostMapping("/{id}/revalidate")
    @SaCheckPermission("production:order:edit")
    public Result<ManufacturingRequirementConfirmationService.Detail> revalidate(@PathVariable Long id) {
        return Result.success(confirmations.revalidate(id));
    }
    public record CancelRequest(String reason) {}
    @PostMapping("/{id}/cancel")
    @SaCheckPermission("production:order:edit")
    public Result<ManufacturingRequirementConfirmationService.Detail> cancel(@PathVariable Long id,@RequestBody CancelRequest request) {
        return Result.success(confirmations.cancel(id,request.reason()));
    }
    @PostMapping("/{id}/production-orders")
    @SaCheckPermission("production:order:add")
    public Result<ManufacturingRequirementState.Execution> production(@PathVariable Long id,@Validated @RequestBody RequirementExecutionRequest request) {
        return Result.success(executions.create(id,DocumentType.PRODUCTION,request));
    }
    @PostMapping("/{id}/purchase-orders")
    @SaCheckPermission("purchase:order:add")
    public Result<ManufacturingRequirementState.Execution> purchase(@PathVariable Long id,@Validated @RequestBody RequirementExecutionRequest request) {
        return Result.success(executions.create(id,DocumentType.PURCHASE,request));
    }
    @GetMapping("/execution-source/{type}/{documentId}")
    @SaCheckPermission("production:order:view")
    public Result<ManufacturingRequirementState.Execution> source(@PathVariable DocumentType type,@PathVariable Long documentId) {
        return Result.success(executions.source(type,documentId));
    }
}
