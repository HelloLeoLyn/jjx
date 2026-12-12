package com.jjx.engineering.image;

/** 工程图片库行：同一附件在产品维度只出现一次。 */
public record EngineeringImageVO(
        Long attachmentId,
        String name,
        String documentType,
        String documentTypeLabel,
        String sourceType,
        String sourceLabel,
        String assocNo,
        Long fileSize,
        Integer width,
        Integer height,
        String fileType,
        boolean image,
        String createdAt,
        /* 作业规范草稿附件清单的打印标记；其它来源/不在清单内为 null（dev-20261211-022）。 */
        Boolean print,
        /* 刀模原图与 PNG 预览成对时，本行使用预览附件，另保留原图下载。 */
        Long originalAttachmentId,
        String originalName) {
}
