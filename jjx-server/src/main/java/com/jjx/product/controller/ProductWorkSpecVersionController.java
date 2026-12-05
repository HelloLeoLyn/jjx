package com.jjx.product.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.service.ProductWorkSpecVersionService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 产品作业规范发布版本（dev-20261011-008）
 * 发布 = 固化不可变版本；列表/详情只读；发布权限点 product:work-spec:publish。
 */
@RestController
@RequestMapping("/product")
@RequiredArgsConstructor
public class ProductWorkSpecVersionController {

    private final ProductWorkSpecVersionService service;

    @PostMapping("/{productId}/work-spec/publish")
    @SaCheckPermission("product:work-spec:publish")
    @Log(module = "产品作业规范", action = "发布规范版本", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#productId")
    public Result<ProductWorkSpecVersion> publish(@PathVariable Long productId,
                                                  @RequestParam(required = false) String changeSummary,
                                                  @RequestParam(required = false) String revision) {
        return Result.success(service.publish(productId, changeSummary, revision));
    }

    @GetMapping("/{productId}/work-spec/versions")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view"}, mode = SaMode.OR)
    public Result<List<ProductWorkSpecVersion>> list(@PathVariable Long productId) {
        return Result.success(service.list(productId));
    }

    /** 停用版本（PUBLISHED → RETIRED，不硬删；dev-20261011-033）。 */
    @PostMapping("/work-spec/versions/{versionId}/retire")
    @SaCheckPermission("product:work-spec:publish")
    @Log(module = "产品作业规范", action = "停用规范版本", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#result.data.productId")
    public Result<ProductWorkSpecVersion> retire(@PathVariable Long versionId) {
        return Result.success(service.retire(versionId));
    }

    /** 恢复版本（RETIRED → PUBLISHED；dev-20261011-033）。 */
    @PostMapping("/work-spec/versions/{versionId}/restore")
    @SaCheckPermission("product:work-spec:publish")
    @Log(module = "产品作业规范", action = "恢复规范版本", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#result.data.productId")
    public Result<ProductWorkSpecVersion> restore(@PathVariable Long versionId) {
        return Result.success(service.restore(versionId));
    }

    @GetMapping("/work-spec/versions/{versionId}")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view", "sales:order:view", "production:order:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> detail(@PathVariable Long versionId) {
        return Result.success(service.detail(versionId));
    }

    /** 版本差异预览：已发布快照 vs 当前工作态（dev-20261011-023）。 */
    @GetMapping("/work-spec/versions/{versionId}/diff")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view", "sales:order:view", "production:order:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> diff(@PathVariable Long versionId) {
        return Result.success(service.diff(versionId));
    }

    /** 列表用：批量查「最新发布版本 + 有无未发布改动」（dev-20261011-027，只读）。 */
    @GetMapping("/work-spec/status")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view"}, mode = SaMode.OR)
    public Result<List<Map<String, Object>>> statuses(@RequestParam("productIds") List<Long> productIds) {
        return Result.success(service.statuses(productIds));
    }

    /**
     * 列表页：按制定状态、负责人、客户筛选并在后端分页（任务码 dev-20261205-013，只读）。
     * 与 /product/page 分开，产品分页接口语义不变；响应含 records/total/owners。
     */
    @GetMapping("/work-spec/filter-page")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> filterPage(@RequestParam(required = false) String status,
                                                  @RequestParam(required = false) Long preparedById,
                                                  @RequestParam(required = false, defaultValue = "false") boolean mine,
                                                  @RequestParam(required = false) Long customerId,
                                                  @RequestParam(required = false) String productCode,
                                                  @RequestParam(required = false) String productName,
                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        Long ownerId = mine ? SecurityUtils.getUserId() : preparedById;
        return Result.success(service.filterPage(status, ownerId, customerId,
                productCode, productName, pageNum, pageSize));
    }

    /** 任意两个已发布版本的字段级比较（dev-20261011-028，只读）。 */
    @GetMapping("/work-spec/compare")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view", "sales:order:view", "production:order:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> compare(@RequestParam Long versionA, @RequestParam Long versionB) {
        return Result.success(service.compare(versionA, versionB));
    }
}
