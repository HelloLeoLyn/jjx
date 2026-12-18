package com.jjx.production.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 同键同体回读，同键异体拒绝；供给一律从服务端重新读取。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RequirementConfirmRequest extends RequirementPreviewRequest {
    @NotBlank @Size(max=80)
    private String idempotencyKey;
    @NotBlank @Size(min=64,max=64)
    private String previewToken;
    /** 默认 true；false 只保存方案，不占用库存。 */
    private Boolean reserve;
}
