package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 油墨账本只读查询 + 盘点/红冲写入；不改库存模块口径。 */
@RestController
@RequestMapping("/engineering/printing/ink-ledger")
@RequiredArgsConstructor
public class InkLedgerController {
    private final InkLedgerService service;
    private final InkLedgerQuery query;

    /** 色号汇总：收/发/调整/结存。 */
    @GetMapping("/summary")
    @SaCheckPermission("ink:view")
    public Result<List<Map<String, Object>>> summary(@RequestParam(required = false) String keyword) {
        return Result.success(query.summary(keyword));
    }

    /** 按色号下钻到罐/批次。 */
    @GetMapping("/batches")
    @SaCheckPermission("ink:view")
    public Result<List<Map<String, Object>>> batches(@RequestParam String colorNo) {
        if (colorNo == null || colorNo.isBlank()) throw new BusinessException("请选择色号");
        return Result.success(query.batches(colorNo));
    }

    /** 流水明细。 */
    @GetMapping
    @SaCheckPermission("ink:view")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String colorNo,
                                            @RequestParam(required = false) Long batchId,
                                            @RequestParam(defaultValue = "1") int pageNum,
                                            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(query.list(colorNo, batchId, Math.max(1, pageNum), Math.max(1, Math.min(100, pageSize))));
    }

    /** 反例巡检：派生剩余量与账本重算不一致的批次（正常为空）。 */
    @GetMapping("/reconcile")
    @SaCheckPermission("ink:view")
    public Result<List<Map<String, Object>>> reconcile() {
        return Result.success(query.reconcile());
    }

    @PostMapping("/adjust")
    @SaCheckPermission("ink:edit")
    public Result<Map<String, Object>> adjust(@RequestBody InkLedgerCommands.Adjust input) {
        return Result.success(service.adjust(input));
    }

    @PostMapping("/{ledgerId}/reverse")
    @SaCheckPermission("ink:edit")
    public Result<Map<String, Object>> reverse(@PathVariable long ledgerId,
                                               @RequestBody InkLedgerCommands.Reverse input) {
        return Result.success(service.reverse(ledgerId, input));
    }
}
