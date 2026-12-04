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
        String createdAt) {
}
