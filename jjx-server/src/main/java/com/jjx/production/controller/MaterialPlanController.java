package com.jjx.production.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.production.domain.dto.MaterialPlanRequest;
import com.jjx.production.domain.vo.MaterialPlanView;
import com.jjx.production.service.MaterialPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 工单用料计算统一方案接口（dev-20261218-002）；不新增页面/表。 */
@RestController
@RequestMapping("/production/material-plan")
@RequiredArgsConstructor
@Tag(name = "工单用料方案")
public class MaterialPlanController {
    private final MaterialPlanService service;

    @PostMapping("/preview")
    @Operation(summary = "按销售订单/生产工单/生产计划预览三层用料方案")
    @SaCheckPermission(value = {"production:order:view", "sales:order:view"}, mode = SaMode.OR)
    public Result<MaterialPlanView> preview(@RequestBody MaterialPlanRequest request) {
        if (MaterialPlanService.isProductionPlanSource(request.getSourceType()))
            cn.dev33.satoken.stp.StpUtil.checkPermission("production:order:view");
        return Result.success(service.preview(request));
    }

    @PostMapping("/save")
    @Operation(summary = "保存用料方案并按勾选状态预占库存")
    @SaCheckPermission(value = {"production:order:edit", "sales:order:edit"}, mode = SaMode.OR)
    public Result<MaterialPlanView> save(@RequestBody MaterialPlanRequest request) {
        return Result.success(service.save(request));
    }
}
