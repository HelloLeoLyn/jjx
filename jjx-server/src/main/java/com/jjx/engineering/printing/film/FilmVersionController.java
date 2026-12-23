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

import static com.jjx.engineering.printing.film.FilmVersionModels.*;

/** 版本维护独立入口；旧 /films 继续表示历史设计素材，004/005按本协议接入。 */
@RestController
@RequestMapping("/engineering/printing/products/{productId}/film-master")
@RequiredArgsConstructor
public class FilmVersionController {
    private final FilmVersionService service;
    private final FilmDraftService drafts;
    private final ObjectMapper objectMapper;
    @PostMapping
    @SaCheckPermission("engineering:film:edit")
    public Result<?> createMaster(@PathVariable long productId) { return Result.success(service.createMaster(productId)); }

    /** 打开编辑：有草稿返回草稿，否则按最新发布版复制一份 DRAFT（dev-20261208-137）。 */
    @PostMapping("/draft")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> ensureDraft(@PathVariable long productId) { return Result.success(drafts.ensure(productId)); }

    @GetMapping("/draft")
    @SaCheckPermission("engineering:film:view")
    public Result<?> readDraft(@PathVariable long productId) { return Result.success(drafts.read(productId)); }

    /** 整份草稿保存：command=表头+色版行；images 与 imageSlots 一一对应。 */
    @PutMapping(value = "/draft", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<?> saveDraft(@PathVariable long productId,
                               @RequestPart("command") String command,
                               @RequestPart(value = "design", required = false) MultipartFile design,
                               @RequestPart(value = "images", required = false) List<MultipartFile> images,
                               @RequestPart(value = "imageSlots", required = false) String imageSlots) {
        FilmCommands.DraftSave input;
        List<Integer> slots;
        try {
            input = objectMapper.readValue(command, FilmCommands.DraftSave.class);
            slots = imageSlots == null || imageSlots.isBlank()
                    ? List.of() : objectMapper.readValue(imageSlots, new TypeReference<List<Integer>>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "草稿参数格式错误");
        }
        return Result.success(drafts.save(productId, input, design, images, slots));
    }

    /** 工作台发布预检：只读校验草稿与摘要；不通过时按钮不出现，最终发布仍由服务端复核。 */
    @GetMapping("/draft/publish-precheck")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> publishPrecheck(@PathVariable long productId) {
        return Result.success(drafts.publishPrecheck(productId));
    }

    /** 定版发布：草稿转 PUBLISHED，版本号 +1，仅变化行换生效指针。 */
    @PostMapping("/draft/publish")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> publishDraft(@PathVariable long productId, @RequestBody FilmCommands.DraftPublish input) {
        return Result.success(drafts.publish(productId, input));
    }

    /** 放弃草稿：删除 DRAFT 与本次新建/换图附件，版本与指针不变。 */
    @DeleteMapping("/draft")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> discardDraft(@PathVariable long productId) { return Result.success(drafts.discard(productId)); }
    @GetMapping("/versions")
    @SaCheckPermission("engineering:film:view")
    public Result<?> versions(@PathVariable long productId,@RequestParam(defaultValue="1") int pageNum,
                              @RequestParam(defaultValue="20") int pageSize) { return Result.success(service.list(productId,pageNum,pageSize)); }
    @GetMapping("/versions/{versionId}")
    @SaCheckPermission("engineering:film:view")
    public Result<?> detail(@PathVariable long productId,@PathVariable long versionId) { return Result.success(service.detail(productId,versionId)); }
    @PostMapping("/versions")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> create(@PathVariable long productId,@RequestBody Draft input) { return Result.success(service.create(productId,input)); }
    @PutMapping("/versions/{versionId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> update(@PathVariable long productId,@PathVariable long versionId,@RequestBody Draft input) { return Result.success(service.update(productId,versionId,input)); }
    @PostMapping("/versions/{versionId}/publish")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> publish(@PathVariable long productId,@PathVariable long versionId,@RequestBody Revision input) { return Result.success(service.publish(productId,versionId,input)); }
}
