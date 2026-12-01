package com.jjx.engineering.printing.screen;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 网版多图案与开工找版接口（任务码 dev-20261201-006）。
 * 权限沿用网版现有 engineering:screen-resource:view / engineering:resource:edit，不新增权限点。
 */
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class ScreenPlatePatternController {
    private final ScreenPlatePatternService service;

    public record AttachPatterns(List<Long> artworkIds) {}

    @ExceptionHandler(cn.dev33.satoken.exception.NotPermissionException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public Result<Void> denied() { return Result.error(403, "无权维护网版图案或查询开工用版"); }

    @GetMapping("/screen-plates/{plateId}/patterns")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<List<Map<String, Object>>> patterns(@PathVariable long plateId) {
        return Result.success(service.patterns(plateId));
    }

    @PostMapping("/screen-plates/{plateId}/patterns")
    @SaCheckPermission("engineering:resource:edit")
    public Result<Map<String, Object>> attach(@PathVariable long plateId, @RequestBody AttachPatterns command) {
        return Result.success(service.register(plateId, command == null ? null : command.artworkIds()));
    }

    /** 开工找版：图案 + 目数 + 印法，返回当前可用网版。 */
    @GetMapping("/screen-plates/usable")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<List<Map<String, Object>>> usable(@RequestParam long artworkId,
                                                    @RequestParam(required = false) Integer mesh,
                                                    @RequestParam(required = false) String printSide) {
        return Result.success(service.usablePlates(artworkId, mesh, printSide));
    }
}
