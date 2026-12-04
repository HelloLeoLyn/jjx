package com.jjx.system.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.system.domain.dto.AttachmentTypeDTO;
import com.jjx.system.domain.vo.AttachmentTypeNodeVO;
import com.jjx.system.service.AttachmentDocumentTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 公共附件类型维护：一级分类 + 二级类型（树），来源与隐藏都是显式字段，不再借用字典 ext_data。 */
@Tag(name = "系统模块 - 公共附件类型")
@RestController
@RequestMapping("/system/attachment-type")
@RequiredArgsConstructor
public class SysAttachmentTypeController {

    private final AttachmentDocumentTypeService types;

    @Operation(summary = "附件类型树")
    @SaCheckPermission("system:attachment-type:view")
    @GetMapping("/tree")
    public Result<List<AttachmentTypeNodeVO>> tree() {
        return Result.success(types.tree());
    }

    @Operation(summary = "可选来源白名单（唯一来源：后端策略表）")
    @SaCheckPermission("system:attachment-type:view")
    @GetMapping("/sources")
    public Result<List<String>> sources() {
        return Result.success(types.sourceOptions());
    }

    @Operation(summary = "新增附件类型")
    @SaCheckPermission("system:attachment-type:edit")
    @PostMapping
    public Result<Long> create(@Validated @RequestBody AttachmentTypeDTO dto) {
        return Result.success(types.create(dto));
    }

    @Operation(summary = "修改附件类型")
    @SaCheckPermission("system:attachment-type:edit")
    @PutMapping("/{typeId}")
    public Result<Void> update(@PathVariable Long typeId, @Validated @RequestBody AttachmentTypeDTO dto) {
        dto.setTypeId(typeId);
        types.update(typeId, dto);
        return Result.success();
    }

    @Operation(summary = "启用/停用附件类型")
    @SaCheckPermission("system:attachment-type:edit")
    @PutMapping("/{typeId}/status")
    public Result<Void> changeStatus(@PathVariable Long typeId, @RequestParam Integer isActive) {
        types.changeStatus(typeId, isActive);
        return Result.success();
    }

    @Operation(summary = "删除附件类型（无下级且无引用才允许）")
    @SaCheckPermission("system:attachment-type:edit")
    @DeleteMapping("/{typeId}")
    public Result<Void> delete(@PathVariable Long typeId) {
        types.delete(typeId);
        return Result.success();
    }
}
