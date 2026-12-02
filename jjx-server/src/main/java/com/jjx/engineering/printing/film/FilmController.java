package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 印刷三对象模型接口（任务码 dev-20261202-003）：档案查询/新建/编辑/出片申请。
 * 权限沿用 engineering:film:view / engineering:film:edit，不新增权限点。
 */
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmController {
    private final FilmService service;

    @ExceptionHandler(cn.dev33.satoken.exception.NotPermissionException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public Result<Void> denied() { return Result.error(403, "无权维护印刷档案"); }

    @GetMapping("/films")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) Integer pageNum,
                                            @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.list(keyword, status, pageNum, pageSize));
    }

    @GetMapping("/films/{filmId}")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> detail(@PathVariable long filmId) {
        return Result.success(service.detail(filmId));
    }

    @PostMapping("/films")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> create(@RequestBody FilmCommands.Create command) {
        return Result.success(service.create(command));
    }

    @PutMapping("/films/{filmId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> update(@PathVariable long filmId, @RequestBody FilmCommands.Update command) {
        return Result.success(service.update(filmId, command));
    }

    @PostMapping("/films/{filmId}/requests/{requestId}/receipts")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> receive(@PathVariable long filmId, @PathVariable long requestId,
                                               @RequestBody FilmCommands.Receive command) {
        return Result.success(service.receive(filmId, requestId, command));
    }

    @PostMapping("/films/{filmId}/requests")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> issue(@PathVariable long filmId, @RequestBody FilmCommands.Issue command) {
        return Result.success(service.issue(filmId, command));
    }
}
