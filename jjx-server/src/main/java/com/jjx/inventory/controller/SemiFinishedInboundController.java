package com.jjx.inventory.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.save.SemiInboundCreateDTO;
import com.jjx.inventory.service.impl.SemiFinishedInboundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 半成品入库（dev-20261213-025）：工单停工/完工时按项目集合登记半成品。
 *
 * <p>生成「待确认入库」单，仓库确认选库位后才入库，不在本接口直接过账。</p>
 */
@Tag(name = "半成品入库")
@RestController
@RequestMapping("/inventory/inbound/semi")
@RequiredArgsConstructor
public class SemiFinishedInboundController {

    private final SemiFinishedInboundService semiFinishedInboundService;

    @PostMapping
    @Operation(summary = "按工单+项目集合生成半成品待确认入库单")
    @SaCheckPermission(value = {"inventory:semi:inbound", "inventory:inbound:add", "inventory:inbound:edit", "inventory:material:add"},
            mode = SaMode.OR)
    public Result<Long> create(@Valid @RequestBody SemiInboundCreateDTO dto) {
        return Result.success(semiFinishedInboundService.createFromProduction(
                dto.getOrderId(), dto.getProcessIds(), dto.getQuantity(), dto.getRemark()));
    }
}
