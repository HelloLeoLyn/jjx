package com.jjx.inventory.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.vo.SemiBatchRowVO;
import com.jjx.inventory.dto.vo.SemiLedgerRowVO;
import com.jjx.inventory.service.impl.SemiLedgerQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 半成品台账（dev-20261213-026）：收/发/结存三栏 + 批次与库龄。
 *
 * <p>只读；结存与收发均由库存行/流水派生，没有台账表。</p>
 */
@Tag(name = "半成品台账")
@RestController
@RequestMapping("/inventory/semi-ledger")
@RequiredArgsConstructor
public class SemiLedgerController {

    private final SemiLedgerQueryService semiLedgerQueryService;

    @GetMapping
    @Operation(summary = "半成品台账（期初/收/发/结存）")
    @SaCheckPermission(value = {"inventory:semi:view", "inventory:stock:view"}, mode = SaMode.OR)
    public Result<List<SemiLedgerRowVO>> ledger(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(required = false) String keyword) {
        return Result.success(semiLedgerQueryService.ledger(start, end, keyword));
    }

    @GetMapping("/aged")
    @Operation(summary = "超龄半成品批次（库龄达阈值，默认 180 天）")
    @SaCheckPermission(value = {"inventory:semi:view", "inventory:stock:view"}, mode = SaMode.OR)
    public Result<List<SemiBatchRowVO>> aged(@RequestParam(required = false, defaultValue = "180") Integer days) {
        return Result.success(semiLedgerQueryService.agedBatches(days));
    }

    @GetMapping("/{materialId}/batches")
    @Operation(summary = "半成品批次明细（含库龄）")
    @SaCheckPermission(value = {"inventory:semi:view", "inventory:stock:view"}, mode = SaMode.OR)
    public Result<List<SemiBatchRowVO>> batches(@PathVariable Long materialId) {
        return Result.success(semiLedgerQueryService.batches(materialId));
    }
}
