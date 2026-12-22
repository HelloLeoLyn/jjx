package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 只提供已有色版的来源产品；不改变通用/product/search的销售发布范围。 */
@RestController
@RequestMapping("/engineering/printing/film-style-products")
@RequiredArgsConstructor
public class FilmStyleProductController {
    private final FilmStyleProductQuery query;

    @GetMapping
    @SaCheckPermission("engineering:film:view")
    public Result<List<FilmStyleProductQuery.ProductOption>> search(@RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "50") int limit) {
        return Result.success(query.search(keyword, limit));
    }
}
