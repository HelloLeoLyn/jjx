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
    private final StyleDisableImpactService disableImpactService;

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

    @GetMapping("/film-copies")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> copies(@RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) Long filmId,
                                              @RequestParam(required = false) Integer pageNum,
                                              @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.copies(keyword, status, filmId, pageNum, pageSize));
    }

    @GetMapping("/styles")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> styles(@RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) Integer pageNum,
                                              @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.styles(keyword, pageNum, pageSize));
    }

    @GetMapping("/styles/{styleId}")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> styleDetail(@PathVariable long styleId) {
        return Result.success(service.styleDetail(styleId));
    }

    @PostMapping("/styles")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> createStyle(@RequestBody FilmCommands.StyleInput command) {
        return Result.success(service.createStyle(command));
    }

    @GetMapping("/styles/{styleId}/editable")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> styleEditable(@PathVariable long styleId) {
        return Result.success(service.styleEditable(styleId));
    }

    @PostMapping("/styles/{styleId}/activate")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> activateStyle(@PathVariable long styleId,@RequestBody FilmCommands.Activate input) {
        return Result.success(service.activateStyle(styleId,input));
    }

    @PostMapping("/styles/{styleId}/disable")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> disableStyle(@PathVariable long styleId) {
        return Result.success(service.changeStyleStatus(styleId, "DISABLED"));
    }

    /** 停用影响预览（dev-20261202-017 阶段一）：五组关联对象，只读。 */
    @GetMapping("/styles/{styleId}/disable-impact")
    @SaCheckPermission("engineering:film:view")
    public Result<?> disableImpact(@PathVariable long styleId) {
        return Result.success(disableImpactService.preview(styleId));
    }

    @GetMapping("/styles/{styleId}/disable-impact/candidates")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> disableCandidates(@PathVariable long styleId,@RequestParam String type,@RequestParam long objectId,
        @RequestParam(required=false) String keyword,@RequestParam(required=false) Integer pageNum,@RequestParam(required=false) Integer pageSize,@RequestParam(required=false) Long proposedTargetId){
        return Result.success(disableImpactService.candidates(styleId,type,objectId,keyword,pageNum,pageSize,proposedTargetId));
    }

    /** 停用并应用档案处置：requestId 幂等，失败整单回滚。 */
    @PostMapping("/styles/{styleId}/disable-impact")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> applyDisableImpact(@PathVariable long styleId,
                                        @RequestBody StyleDisableImpactService.Apply input) {
        return Result.success(disableImpactService.apply(styleId, input));
    }

    @PutMapping("/styles/{styleId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> updateStyle(@PathVariable long styleId,
                                                   @RequestBody FilmCommands.StyleInput command) {
        return Result.success(service.updateStyle(styleId, command));
    }

    @DeleteMapping("/styles/{styleId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Void> deleteStyle(@PathVariable long styleId, @RequestParam int expectedRevision) {
        service.deleteStyle(styleId, expectedRevision);
        return Result.success();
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

    @PostMapping("/films/{filmId}/copies/{copyId}/split")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> split(@PathVariable long filmId, @PathVariable long copyId,
                                             @RequestBody FilmCommands.Split command) {
        return Result.success(service.split(filmId, copyId, command));
    }

    @PostMapping("/films/{filmId}/requests")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> issue(@PathVariable long filmId, @RequestBody FilmCommands.Issue command) {
        return Result.success(service.issue(filmId, command));
    }
}
