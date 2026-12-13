package com.jjx.inventory.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.save.SemiFinishedEnsureDTO;
import com.jjx.inventory.master.SemiFinishedMaterialService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 半成品档案（dev-20261213-021）。
 *
 * <p>半成品 = 机种 + 项目集合；入库时按组合取档案，没有就自动建，已有就复用。
 * 建档不预建、不批量生成，避免出现无人使用的僵尸档案。</p>
 */
@Tag(name = "半成品档案")
@RestController
@RequestMapping("/inventory/material/semi")
@RequiredArgsConstructor
public class SemiFinishedMaterialController {

    private final SemiFinishedMaterialService semiFinishedMaterialService;

    @PostMapping("/ensure")
    @Operation(summary = "按机种+项目集合确保半成品档案存在（不存在则自动建档、存在则复用）")
    @SaCheckPermission(value = {"inventory:semi:inbound", "inventory:material:add", "inventory:inbound:add", "engineering:bom:add"},
            mode = SaMode.OR)
    public Result<SemiFinishedMaterialService.EnsureResult> ensure(@Valid @RequestBody SemiFinishedEnsureDTO dto) {
        return Result.success(semiFinishedMaterialService.ensure(dto.getProductId(), dto.getProcessIds()));
    }
}
