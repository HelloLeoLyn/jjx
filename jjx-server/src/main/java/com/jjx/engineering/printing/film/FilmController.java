package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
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
    private final FilmArchiveService archiveService;
    private final FilmProductArchiveService productArchiveService;
    private final FilmStyleAppendService styleAppendService;
    private final FilmLedgerService ledgerService;
    private final FilmStyleCoPlateService styleCoPlateService;
    private final StyleDisableImpactService disableImpactService;
    private final ObjectMapper objectMapper;

    @ExceptionHandler(cn.dev33.satoken.exception.NotPermissionException.class)
    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public Result<Void> denied() { return Result.error(403, "无权维护印刷档案"); }

    /** 产品菲林台账（dev-20261208-130）：只读返回主档、当前版本、色版行与可用片/版统计。 */
    @GetMapping("/products/{productId}/film-ledger")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> productFilmLedger(@PathVariable long productId) {
        return Result.success(ledgerService.ledger(productId));
    }

    /**
     * 出片申请产品菲林规范分页读模型（任务码 dev-20261222-013）：产品编码/机种号模糊搜索，
     * issueState=ALL/MISSING；MISSING 包含部分及全部缺片，计入共版覆盖；兼容旧版UNISSUED。权限沿用查看权限。
     */
    @GetMapping("/products/film-specs")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> productFilmSpecs(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) String issueState,
                                                       @RequestParam(required = false) Integer pageNum,
                                                       @RequestParam(required = false) Integer pageSize) {
        return Result.success(ledgerService.issueSpecs(keyword, issueState, pageNum, pageSize));
    }

    @GetMapping("/films")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> list(@RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) Integer pageNum,
                                            @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.list(keyword, status, pageNum, pageSize));
    }

    /** 已建档产品ID批量查询（任务码 dev-20261208-134）：前端新建菲林候选过滤，避免逐产品判断。 */
    @GetMapping("/films/archive-product-ids")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Long>> archivedProductIds() {
        return Result.success(ledgerService.archivedProductIds());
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
                                              @RequestParam(required = false) Long impositionId,
                                              @RequestParam(required = false) Long productId,
                                              @RequestParam(required = false) Integer pageNum,
                                              @RequestParam(required = false) Integer pageSize) {
        return Result.success(service.copies(keyword, status, filmId, impositionId, productId, pageNum, pageSize));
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

    /** 手工共版：选择已有色版建立/修改共版关系，传空解除；不做图案、颜色、产品或状态校验。 */
    @PutMapping("/styles/{styleId}/co-plate")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> coPlate(@PathVariable long styleId,
                                               @RequestBody FilmCommands.CoPlate command) {
        return Result.success(styleCoPlateService.set(styleId, command));
    }

    @PostMapping("/styles/{styleId}/disable")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> disableStyle(@PathVariable long styleId) {
        return Result.success(service.changeStyleStatus(styleId, "DISABLED"));
    }

    /** 作废色版行（dev-20261208-122）：终态不可逆，原因与操作人进入维护履历。 */
    @PostMapping("/styles/{styleId}/void")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> voidStyle(@PathVariable long styleId,
                                                 @RequestBody FilmCommands.VoidStyle command) {
        return Result.success(service.voidStyle(styleId, command));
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

    /**
     * 新建档案（设计图 + 样式图片一次提交，事务内落库，失败整单回滚）——dev-20261205-003。
     * command=档案 JSON；images 与 imageSlots 一一对应，slot 是 command.styles 里的行下标。
     */
    @PostMapping(value = "/films/with-files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> createWithFiles(
            @RequestPart("command") String command,
            @RequestPart(value = "design", required = false) MultipartFile design,
            @RequestPart(value = "images", required = false) List<MultipartFile> images,
            @RequestPart(value = "imageSlots", required = false) String imageSlots) {
        FilmCommands.Create create;
        List<Integer> slots;
        try {
            create = objectMapper.readValue(command, FilmCommands.Create.class);
            slots = imageSlots == null || imageSlots.isBlank()
                    ? List.of()
                    : objectMapper.readValue(imageSlots, new TypeReference<List<Integer>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "档案参数格式错误");
        }
        return Result.success(archiveService.createWithFiles(create, design, images, slots));
    }

    /**
     * 产品菲林聚合建单（dev-20261208-121）：一次事务建叶子档案、主档、首版 V1(PUBLISHED)、色版行与图案附件。
     * command=产品与色版行 JSON；images 与 imageSlots 一一对应，slot 是 command.styles 的行下标。
     */
    @PostMapping(value = "/films/product-archive", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> createProductArchive(
            @RequestPart("command") String command,
            @RequestPart(value = "design", required = false) MultipartFile design,
            @RequestPart(value = "images", required = false) List<MultipartFile> images,
            @RequestPart(value = "imageSlots", required = false) String imageSlots) {
        FilmCommands.ProductArchive input;
        List<Integer> slots;
        try {
            input = objectMapper.readValue(command, FilmCommands.ProductArchive.class);
            slots = imageSlots == null || imageSlots.isBlank()
                    ? List.of()
                    : objectMapper.readValue(imageSlots, new TypeReference<List<Integer>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "建档参数格式错误");
        }
        return Result.success(productArchiveService.create(input, design, images, slots));
    }

    /**
     * 已有菲林规范增补色版行（dev-20261208-135）：一次事务新建色版行与图案，基于当前已发布版本
     * 追加该行生成新版本并发布；未变的行沿用原行级指针，已作废行不改状态。
     */
    @PostMapping(value = "/films/product-archive/styles", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> appendProductArchiveStyle(
            @RequestPart("command") String command,
            @RequestPart(value = "image", required = false) MultipartFile image) {
        FilmCommands.AppendStyle input;
        try {
            input = objectMapper.readValue(command, FilmCommands.AppendStyle.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "色版行参数格式错误");
        }
        return Result.success(styleAppendService.append(input, image));
    }

    /** 删除无引用的档案；有引用退回 409 并提示改用停用。 */
    @DeleteMapping("/films/{filmId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<Void> delete(@PathVariable long filmId, @RequestParam int expectedRevision,
                               @RequestParam(required = false) String reason) {
        archiveService.delete(filmId, expectedRevision, reason);
        return Result.success();
    }

    /** 启停档案：只改状态并留痕，不动引用。 */
    @PostMapping("/films/{filmId}/status")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> status(@PathVariable long filmId,
                                              @RequestBody FilmCommands.StatusChange command) {
        return Result.success(archiveService.changeStatus(filmId, command));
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

    /** 按菲林版本与所选样式出片（dev-20261207-005）：版本身份写入实体片来源，绝不追最新。 */
    @PostMapping("/films/{filmId}/film-versions/{versionId}/requests")
    @SaCheckPermission("engineering:film:edit")
    public Result<Map<String, Object>> issueVersion(@PathVariable long filmId, @PathVariable long versionId,
                                                    @RequestBody FilmCommands.IssueVersion command) {
        return Result.success(service.issueVersion(filmId, versionId, command));
    }
}
