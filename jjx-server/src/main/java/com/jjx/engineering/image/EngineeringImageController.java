package com.jjx.engineering.image;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.core.result.Result;
import com.jjx.product.domain.dto.ProductWorkSpecDraftDTO;
import com.jjx.product.service.ProductWorkSpecService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 工程图片库：按产品统一查看菲林、样式、刀模、作业规范四类工程图片。 */
@RestController
@RequestMapping("/engineering/images")
@RequiredArgsConstructor
public class EngineeringImageController {
    private final EngineeringImageService service;
    private final ProductWorkSpecService workSpecService;

    @GetMapping
    @SaCheckPermission(value = {"engineering:drawing:view", "product:spec:view"}, mode = SaMode.OR)
    public Result<Map<String, Object>> list(
            @RequestParam("productId") Long productId,
            @RequestParam(value = "documentType", required = false) String documentType,
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return Result.success(service.list(productId, documentType, source, keyword, pageNum, pageSize));
    }

    /** 图片库专用：改草稿内附件的资料类型（engineering:drawing:edit，不要求是制定负责人）。 */
    @PutMapping("/{productId}/attachments/{attachmentId}/type")
    @SaCheckPermission("engineering:drawing:edit")
    public Result<Map<String, Object>> updateType(
            @PathVariable("productId") Long productId,
            @PathVariable("attachmentId") Long attachmentId,
            @RequestBody Map<String, Object> body) {
        String documentType = body.get("documentType") == null ? null : String.valueOf(body.get("documentType"));
        ObjectNode result = workSpecService.updateImageAttachmentType(productId, attachmentId, documentType);
        return Result.success(Map.of("revision", result.path("revision").asText()));
    }

    /** 图片库专用：把已上传的附件追加进作业规范草稿（engineering:drawing:edit）。 */
    @PostMapping("/{productId}/attachments")
    @SaCheckPermission("engineering:drawing:edit")
    public Result<Map<String, Object>> append(
            @PathVariable("productId") Long productId,
            @RequestBody Map<String, Object> body) {
        List<ProductWorkSpecDraftDTO.File> items = new ArrayList<>();
        Object raw = body.get("items");
        if (raw instanceof List<?> list) {
            for (Object row : list) {
                if (!(row instanceof Map<?, ?> map)) continue;
                Object id = map.get("attachmentId");
                if (id == null) continue;
                ProductWorkSpecDraftDTO.File file = new ProductWorkSpecDraftDTO.File();
                file.setAttachmentId(id instanceof Number n ? n.longValue() : Long.valueOf(String.valueOf(id)));
                file.setDocumentType(map.get("documentType") == null ? null : String.valueOf(map.get("documentType")));
                items.add(file);
            }
        }
        ObjectNode result = workSpecService.appendImageAttachments(productId, items);
        return Result.success(Map.of("revision", result.path("revision").asText()));
    }
}
