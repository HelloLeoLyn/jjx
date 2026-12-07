package com.jjx.biz.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.biz.domain.dto.ChangeRequestSaveDTO;
import com.jjx.biz.service.ChangeRequestService;
import com.jjx.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 变更需求（dev-20261207-021）：来源样品需求单，单头复用 biz_requirement，明细落 biz_requirement_item。
 * 首版只做建单/改草稿/提交/查询；会签审核在 018，执行联动另卡。
 */
@Tag(name = "变更需求")
@RestController
@RequestMapping("/biz/requirement/change-request")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService service;

    @Operation(summary = "新建变更需求（草稿）")
    @SaCheckPermission("engineering:change:add")
    @PostMapping
    public Result<Long> create(@RequestBody ChangeRequestSaveDTO dto) {
        return Result.success(service.create(dto));
    }

    @Operation(summary = "修改变更需求草稿")
    @SaCheckPermission("engineering:change:add")
    @PutMapping("/{requirementId}")
    public Result<Void> update(@PathVariable Long requirementId, @RequestBody ChangeRequestSaveDTO dto) {
        service.update(requirementId, dto);
        return Result.success();
    }

    @Operation(summary = "提交变更需求")
    @SaCheckPermission("engineering:change:add")
    @PostMapping("/{requirementId}/submit")
    public Result<Void> submit(@PathVariable Long requirementId) {
        service.submit(requirementId);
        return Result.success();
    }

    @Operation(summary = "变更需求列表")
    @SaCheckPermission(value = {"engineering:change:view", "sales:sample:view"}, mode = SaMode.OR)
    @GetMapping("/page")
    public Result<Map<String, Object>> page(@RequestParam(defaultValue = "1") int pageNum,
                                            @RequestParam(defaultValue = "20") int pageSize,
                                            @RequestParam(required = false) Integer status,
                                            @RequestParam(required = false) String keyword) {
        return Result.success(service.page(pageNum, pageSize, status, keyword));
    }

    @Operation(summary = "变更需求详情")
    @SaCheckPermission(value = {"engineering:change:view", "sales:sample:view"}, mode = SaMode.OR)
    @GetMapping("/{requirementId}")
    public Result<Map<String, Object>> detail(@PathVariable Long requirementId) {
        return Result.success(service.detail(requirementId));
    }

    @Operation(summary = "带出现行工程资料（样品单 + BOM/路线/菲林/图纸/规范）")
    @SaCheckPermission(value = {"engineering:change:view", "sales:sample:view"}, mode = SaMode.OR)
    @GetMapping("/context/{orderId}")
    public Result<Map<String, Object>> context(@PathVariable Long orderId) {
        return Result.success(service.context(orderId));
    }
}
