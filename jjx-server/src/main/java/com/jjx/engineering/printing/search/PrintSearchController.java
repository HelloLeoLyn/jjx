package com.jjx.engineering.printing.search;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.jjx.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 印刷资源统一搜索（dev-20261125-011）。 */
@Tag(name = "印刷资源搜索")
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class PrintSearchController {

    private final PrintSearchService service;

    @GetMapping("/plate-details/{plateId}")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<PrintSearchRow> plateDetails(@PathVariable long plateId) {
        return Result.success(service.plateDetails(plateId));
    }

    @GetMapping("/search")
    @Operation(summary = "现用网框、网版搜索；生产场景按冻结菲林绑定限定候选")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<IPage<PrintSearchRow>> search(PrintSearchOption option) {
        return Result.success(service.search(option));
    }
    @GetMapping("/search/plates/by-style")
    @Operation(summary = "按版本与样式号查询可用网版（不含样式候选混排）")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<IPage<PrintSearchRow>> platesByStyle(@org.springframework.web.bind.annotation.RequestParam long versionId,
                                                       @org.springframework.web.bind.annotation.RequestParam String styleNo,
                                                       @org.springframework.web.bind.annotation.RequestParam(required = false) Integer pageNum,
                                                       @org.springframework.web.bind.annotation.RequestParam(required = false) Integer pageSize) {
        return Result.success(service.platesByStyle(versionId, styleNo, pageNum, pageSize));
    }

    @GetMapping("/search/plates/{plateId}")
    @Operation(summary = "查询指定网版的关联资料（不改变资源状态）")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<PrintSearchRow> plate(@PathVariable long plateId) {
        return Result.success(service.plate(plateId));
    }
}
