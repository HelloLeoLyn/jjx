package com.jjx.engineering.printing.artwork;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 局部操作记录查询（任务码 dev-20261129-007）。
 * 只按对象类型 + 对象 ID 分页读取 engineering_resource_maintenance，不提供全链聚合。
 */
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class ResourceHistoryController {
    /** 允许查询的资源类型白名单，避免任意 type 扫描履历表。 */
    private static final Set<String> TYPES = Set.of(
            "ARTWORK", "ARTWORK_VERSION", "FILM", "FILM_COPY", "FILM_REQUEST", "SCREEN_PLATE", "SCREEN_FRAME",
            "STYLE");

    private final ResourceHistoryQuery query;

    @ExceptionHandler(cn.dev33.satoken.exception.NotPermissionException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public Result<Void> denied() { return Result.error(403, "无权查看操作记录"); }

    @GetMapping("/resource-history")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> history(@RequestParam String resourceType,
                                               @RequestParam long resourceId,
                                               @RequestParam(required = false) Integer pageNum,
                                               @RequestParam(required = false) Integer pageSize) {
        if (!TYPES.contains(resourceType)) throw new BusinessException(422, "不支持的操作记录类型：" + resourceType);
        if (resourceId <= 0) throw new BusinessException(422, "资源ID无效");
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        List<Map<String, Object>> records = query.page(resourceType, resourceId, size, (page - 1) * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", records);
        result.put("total", query.count(resourceType, resourceId));
        result.put("pageNum", page);
        result.put("pageSize", size);
        return Result.success(result);
    }
}
