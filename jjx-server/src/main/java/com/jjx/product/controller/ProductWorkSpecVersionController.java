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

    /** 提交定版（任务码 dev-20261205-014）：生成待审核版本，审核通过才生效；一步发布入口已下线。 */
    @PostMapping("/{productId}/work-spec/submit")
    @SaCheckPermission("engineering:spec:edit")
    @Log(module = "产品作业规范", action = "提交规范定版", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#productId")
    public Result<ProductWorkSpecVersion> submit(@PathVariable Long productId,
                                                 @RequestParam String changeSummary,
                                                 @RequestParam(required = false) String revision) {
        // 与页签圆点共用同一份 precheck：HTTP 提交入口不再另算一套。
        Map<String, Object> readiness = service.precheck(productId);
        @SuppressWarnings("unchecked")
        List<String> blockers = (List<String>) readiness.getOrDefault("blockers", List.of());
        if (!blockers.isEmpty())
            throw new com.jjx.common.exception.BusinessException(String.join("；", blockers));
        return Result.success(service.submit(productId, changeSummary, revision));
    }

    /** 提交前检查（任务码 dev-20261205-014）：阻断项与本次依据摘要，只读。 */
    @GetMapping("/{productId}/work-spec/precheck")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> precheck(@PathVariable Long productId) {
        return Result.success(service.precheck(productId));
    }

    /** 版本快照就绪（任务码 dev-20261210-026）：版本视图页签圆点按该版快照判定，只读。 */
    @GetMapping("/work-spec/versions/{versionId}/readiness")
    @SaCheckPermission(value = {"product:spec:view", "engineering:spec:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> readiness(@PathVariable Long versionId) {
        return Result.success(service.versionReadiness(versionId));
    }

    /** 审核通过（任务码 dev-20261205-014）：只有 engineering:review / product:review / admin 角色可操作。 */
    @PostMapping("/work-spec/versions/{versionId}/approve")
    @SaCheckPermission("engineering:spec:edit")
    @Log(module = "产品作业规范", action = "审核通过规范版本", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#result.data.productId")
    public Result<ProductWorkSpecVersion> approve(@PathVariable Long versionId) {
        return Result.success(service.approve(versionId));
    }

    /** 审核驳回（任务码 dev-20261205-014）：必填理由，版本置 REJECTED，草稿恢复可编辑。 */
    @PostMapping("/work-spec/versions/{versionId}/reject")
    @SaCheckPermission("engineering:spec:edit")
    @Log(module = "产品作业规范", action = "驳回规范版本", businessType = BusinessType.UPDATE, bizType = "'product'", bizId = "#result.data.productId")
    public Result<ProductWorkSpecVersion> reject(@PathVariable Long versionId,
                                                 @RequestParam String reason) {
        return Result.success(service.reject(versionId, reason));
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
