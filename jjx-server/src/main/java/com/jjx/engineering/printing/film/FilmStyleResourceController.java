package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 色版详情只读清单，权限与产品菲林台账一致，无新增维护入口。 */
@RestController
@RequestMapping("/engineering/printing/styles")
@RequiredArgsConstructor
public class FilmStyleResourceController {
    private final FilmStyleResourceQuery query;
    private final FilmStyleDetailQuery detailQuery;

    @GetMapping("/{styleId}/detail")
    @SaCheckPermission("engineering:film:view")
    public Result<FilmStyleDetailQuery.Detail> detail(@PathVariable long styleId) {
        return Result.success(detailQuery.detail(styleId));
    }

    @GetMapping("/{styleId}/resources")
    @SaCheckPermission("engineering:film:view")
    public Result<FilmStyleResourceQuery.Page> resources(@PathVariable long styleId, @RequestParam String kind,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        FilmStyleResourceQuery.Kind type;
        try { type = FilmStyleResourceQuery.Kind.valueOf(kind); }
        catch (IllegalArgumentException error) { throw new BusinessException(422, "资源类型须为 COPY 或 PLATE"); }
        return Result.success(query.page(styleId, type, pageNum, pageSize));
    }
}
