package com.jjx.engineering.image;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 工程图片库：按产品统一查看菲林、样式、刀模、作业规范四类工程图片。 */
@RestController
@RequestMapping("/engineering/images")
@RequiredArgsConstructor
public class EngineeringImageController {
    private final EngineeringImageService service;

    @GetMapping
    @SaCheckPermission(value = {"engineering:drawing:view", "engineering:work-spec:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> list(
            @RequestParam("productId") Long productId,
            @RequestParam(value = "documentType", required = false) String documentType,
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return Result.success(service.list(productId, documentType, source, keyword, pageNum, pageSize));
    }
}
