package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.jjx.common.core.result.Result;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmCopyLifecycleController {
    private final FilmCopyLifecycleService service;

    @GetMapping("/film-copies/{copyId}/timeline")
    @SaCheckPermission("engineering:film:view")
    public Result<?> timeline(@PathVariable long copyId) {
        return Result.success(service.timeline(copyId));
    }

    @GetMapping("/films/{filmId}/requests/{requestId}/pending-copies")
    @SaCheckPermission("engineering:film:view")
    public Result<?> pending(@PathVariable long filmId, @PathVariable long requestId) {
        return Result.success(service.pending(filmId, requestId));
    }

    @PostMapping("/film-copies/{copyId}/actions")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> action(@PathVariable long copyId, @RequestBody FilmCommands.CopyAction input) {
        return Result.success(service.action(copyId, input));
    }

    /** 实物拆片（dev-20261209-002）：不依赖 film_id，拼版片也可拆；子片不再自动建 film 档案。 */
    @PostMapping("/film-copies/{copyId}/split")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> split(@PathVariable long copyId, @RequestBody FilmCommands.Split input) {
        return Result.success(service.split(copyId, input));
    }

    @PutMapping("/film-copies/{copyId}/metadata")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> updateMetadata(@PathVariable long copyId, @RequestBody FilmCommands.CopyMetadata input) {
        return Result.success(service.updateMetadata(copyId, input));
    }
}
