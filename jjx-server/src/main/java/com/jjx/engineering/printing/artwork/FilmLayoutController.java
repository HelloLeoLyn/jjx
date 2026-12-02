package com.jjx.engineering.printing.artwork;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 菲林拼版（菲林号）与菲林片拆分接口（任务码 dev-20261201-005，编辑 dev-20261201-021）。
 * 权限沿用 engineering:film:view / engineering:film:edit，不新增权限点。
 */
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmLayoutController {
    private final FilmLayoutService service;

    @ExceptionHandler(cn.dev33.satoken.exception.NotPermissionException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public Result<Void> denied() { return Result.error(403, "无权办理菲林拼版或拆片"); }

    @GetMapping("/film-layouts")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) Long artworkId) {
        return Result.success(service.list(keyword, status, artworkId));
    }

    /** 实体片覆盖的图案（出片后的片与拼版片展示）。 */
    @GetMapping("/film-copies/{filmId}/patterns")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String, Object>>> copyPatterns(@PathVariable long filmId) {
        return Result.success(service.copyPatterns(filmId));
    }

    @GetMapping("/film-layouts/{filmId}")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> detail(@PathVariable long filmId) {
        return Result.success(service.detail(filmId));
    }

    @PostMapping("/film-layouts")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> create(@RequestBody FilmLayoutCommands.CreateFilm command) {
        return Result.success(service.create(command));
    }

    /** 编辑拼版：名称/备注/图案集合；expectedRevision 与 print_film.lock_version 比对（dev-20261201-021）。 */
    @PutMapping("/film-layouts/{filmId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> update(@PathVariable long filmId,
                                              @RequestBody FilmLayoutCommands.Update command) {
        return Result.success(service.update(filmId, command));
    }

    @PostMapping("/film-copies/{filmId}/split")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> split(@PathVariable long filmId,
                                             @RequestBody FilmLayoutCommands.Split command) {
        return Result.success(service.split(filmId, command));
    }
}
