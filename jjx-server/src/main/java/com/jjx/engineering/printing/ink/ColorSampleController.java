package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 色号选择器的只读色卡接口：返回色号、名称、分组与屏幕色值（未设色时为 null）。 */
@RestController
@RequestMapping("/engineering/printing/color-samples")
@RequiredArgsConstructor
public class ColorSampleController {
    private final ColorSampleQuery query;

    @GetMapping
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                  @RequestParam(defaultValue = "200") int limit) {
        return Result.success(query.list(keyword, Math.max(1, Math.min(limit, 500))));
    }
}
