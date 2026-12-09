package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 菲林拼版接口（任务码 dev-20261208-160）：拼版读模型、新建/编辑、启停与按拼版出片。
 * 权限沿用 engineering:film:view / engineering:film:edit，不新增权限点。
 */
@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmImpositionController {
    private final FilmImpositionService service;

    /** 拼版分页：status=ACTIVE 供出片候选；productId 供追溯页筛出覆盖该产品的拼版。 */
    @GetMapping("/film-impositions")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) Long productId,
                                            @RequestParam(required = false) Integer pageNum,
                                            @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.page(keyword, status, productId, pageNum, pageSize));
    }

    @GetMapping("/film-impositions/{impositionId}")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> detail(@PathVariable long impositionId) {
        return Result.success(service.detail(impositionId));
    }

    /** 新建拼版：一次落拼版号（IM-YYMM-####）与全部行；行 = 色版行 + 来源版本 + 版面位置。 */
    @PostMapping("/film-impositions")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> create(@RequestBody FilmImpositionCommands.Save command) {
        throw disabled();
    }

    /** 编辑拼版：整体替换行；已出片快照不受影响。 */
    @PutMapping("/film-impositions/{impositionId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> update(@PathVariable long impositionId,
                                              @RequestBody FilmImpositionCommands.Save command) {
        throw disabled();
    }

    @PostMapping("/film-impositions/{impositionId}/status")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> status(@PathVariable long impositionId,
                                              @RequestBody FilmImpositionCommands.Status command) {
        throw disabled();
    }

    /**
     * 绑定/更换拼版图（dev-20261209-001）：文件先经 /system/attachment/upload 上传
     * （bizType=film_imposition、bizId=拼版ID），这里只按附件ID绑定并记录版式指纹；换图不覆盖旧图。
     */
    @PostMapping("/film-impositions/{impositionId}/design")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> design(@PathVariable long impositionId,
                                              @RequestBody FilmImpositionCommands.Design command) {
        throw disabled();
    }

    /** 按拼版出片：一次生成 quantity 张实体片，每张覆盖拼版全部行，每行按自己的版本冻结。 */
    @PostMapping("/film-impositions/{impositionId}/requests")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> issue(@PathVariable long impositionId,
                                             @RequestBody FilmImpositionCommands.Issue command) {
        throw disabled();
    }

    /** 拼版写入口已停用（dev-20261208-165），历史数据保留只读。 */
    private static BusinessException disabled() {
        return new BusinessException(410, "拼版维护已停用，出片请使用「新建底片 / 出片」单一流程");
    }
}
