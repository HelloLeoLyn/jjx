package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 油墨标准配方库（dev-20261216-018）：读 ink:view，写 ink:edit；配方保存不扣料。 */
@RestController
@RequestMapping("/engineering/printing/ink-formulas")
@RequiredArgsConstructor
public class InkFormulaController {
    private final InkFormulaService service;
    private final InkFormulaQuery query;
    private final InkBatchQuery batchQuery;

    @GetMapping
    @SaCheckPermission("ink:view")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String colorNo,
                                            @RequestParam(required = false) Integer status,
                                            @RequestParam(defaultValue = "1") int pageNum,
                                            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(query.list(keyword, colorNo, status,
                Math.max(1, pageNum), Math.max(1, Math.min(100, pageSize))));
    }

    /** 调配页带出：按色号取启用配方；多条启用时返回最近更新并说明，无启用时 formula=null 且给 message。 */
    @GetMapping("/enabled")
    @SaCheckPermission("ink:view")
    public Result<Map<String, Object>> enabled(@RequestParam String colorNo) {
        return Result.success(query.enabled(colorNo));
    }

    /** 调配页「复制上一罐」：最近一张同色号未撤销且有原料明细的调配单；无记录时 data=null。 */
    @GetMapping("/last-batch")
    @SaCheckPermission("ink:view")
    public Result<Map<String, Object>> lastBatch(@RequestParam String colorNo) {
        return Result.success(batchQuery.previousFormula(colorNo));
    }

    @GetMapping("/{id}")
    @SaCheckPermission("ink:view")
    public Result<Map<String, Object>> detail(@PathVariable long id) {
        return Result.success(query.detail(id));
    }

    @PostMapping
    @SaCheckPermission("ink:edit")
    public Result<Map<String, Object>> create(@RequestBody InkFormulaCommands.Save input) {
        return Result.success(service.create(input));
    }

    @PutMapping("/{id}")
    @SaCheckPermission("ink:edit")
    public Result<Map<String, Object>> update(@PathVariable long id, @RequestBody InkFormulaCommands.Save input) {
        return Result.success(service.update(id, input));
    }

    @PutMapping("/{id}/status")
    @SaCheckPermission("ink:edit")
    public Result<Map<String, Object>> status(@PathVariable long id, @RequestBody InkFormulaCommands.Status input) {
        return Result.success(service.status(id, input));
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission("ink:edit")
    public Result<Void> delete(@PathVariable long id) {
        service.delete(id);
        return Result.success();
    }
}
