package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmCopyLifecycleController {
    private final FilmCopyLifecycleService service;
    private final FilmMultiIssueService multiIssue;
    private final FilmCopyLifecycleQuery query;
    private final EngineeringStorageLocationQuery storageLocations;
    private final ObjectMapper objectMapper;

    /**
     * 出片申请（dev-20261209-013）：多产品多行 + 可选本次底片图，生成 biz_request(PRINT_FILM)
     * 与逐张片身份，状态「待出片」；不生成可用底片。单产品全选可直接取档案设计图。
     */
    @PostMapping(value = "/film-copies/issue", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission("engineering:film:edit")
    public Result<?> issue(@RequestPart("command") String command,
                           @RequestPart(value = "design", required = false) MultipartFile design) {
        FilmCommands.MultiIssue input;
        try {
            input = objectMapper.readValue(command, FilmCommands.MultiIssue.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new BusinessException(422, "出片申请参数格式错误");
        }
        return Result.success(multiIssue.apply(input, design));
    }

    /** 出片登记（dev-20261209-013）：纯登记动作，待出片 → 待回片；不驱动外部系统。 */
    @PostMapping("/film-copies/{copyId}/issue")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> issueCopy(@PathVariable long copyId, @RequestBody FilmCommands.CopyIssue input) {
        return Result.success(service.issueCopy(copyId, input));
    }

    /** 单张回片登记（dev-20261209-013）：录片号/尺寸/材质/厚度/位置，待回片 → 可用。 */
    @PostMapping("/film-copies/{copyId}/receipt")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> receiveCopy(@PathVariable long copyId, @RequestBody FilmCommands.CopyReceipt input) {
        return Result.success(service.receiveCopy(copyId, input));
    }

    /** 菲林库位选择器使用的菲林仓ID（WH-FLM，dev-20261216-031）。 */
    @GetMapping("/film-copies/location-warehouse")
    @SaCheckPermission(value={"engineering:film:view","engineering:film:edit"},mode=SaMode.OR)
    public Result<Long> filmLocationWarehouse() {
        return Result.success(storageLocations.filmWarehouseId());
    }

    /** 菲林库位选择器：仅 WH-FLM 启用末级位远程搜索（dev-20261216-031）。 */
    @GetMapping("/film-copies/location-leaves")
    @SaCheckPermission(value={"engineering:film:view","engineering:film:edit"},mode=SaMode.OR)
    public Result<List<EngineeringStorageLocationQuery.LocationRef>> filmLocationLeaves(
            @RequestParam(required=false) String keyword,
            @RequestParam(required=false, defaultValue="50") Integer limit) {
        return Result.success(storageLocations.filmLeaves(keyword, limit));
    }

    /** 菲林库位选择器：已选库位回显（仅 WH-FLM 内，dev-20261216-031）。 */
    @GetMapping("/film-copies/location-leaves/{locationId}")
    @SaCheckPermission(value={"engineering:film:view","engineering:film:edit"},mode=SaMode.OR)
    public Result<EngineeringStorageLocationQuery.LocationRef> filmLocationLeaf(
            @PathVariable Long locationId) {
        return Result.success(storageLocations.filmLocation(locationId));
    }

    /** 菲林片最近使用的存放位置（任务码 dev-20261212-008）：单表 distinct，最近使用倒序，最多 20 条。 */
    @GetMapping("/film-copies/locations")
    @SaCheckPermission("engineering:film:view")
    public Result<List<String>> recentLocations(@RequestParam(defaultValue = "20") int limit) {
        return Result.success(query.recentLocations(limit));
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
