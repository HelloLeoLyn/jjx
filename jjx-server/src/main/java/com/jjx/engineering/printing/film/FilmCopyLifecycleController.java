package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmCopyLifecycleController {
    private final FilmCopyLifecycleService service;
    private final FilmMultiIssueService multiIssue;
    private final ObjectMapper objectMapper;

    /** 底片出片单一流程（dev-20261208-165）：多产品多行 + 可选本次底片图；单产品全选可直接取档案设计图。 */
    @PostMapping(value = "/film-copies/issue", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<?> issue(@RequestPart("command") String command,
                           @RequestPart(value = "design", required = false) MultipartFile design) {
        FilmCommands.MultiIssue input;
        try {
            input = objectMapper.readValue(command, FilmCommands.MultiIssue.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "出片参数格式错误");
        }
        return Result.success(multiIssue.issue(input, design));
    }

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

    /** 子片换图（dev-20261209-003）：附件已按 bizType=film_copy 上传；换图保留旧附件并记维护履历。 */
    @PostMapping("/film-copies/{copyId}/design")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> design(@PathVariable long copyId, @RequestBody FilmCommands.CopyDesign input) {
        return Result.success(service.bindDesign(copyId, input));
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
