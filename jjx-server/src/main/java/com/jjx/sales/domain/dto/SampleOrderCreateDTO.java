package com.jjx.sales.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 新增样品单 DTO（直接选客户+产品，报价单为可选来源）
 */
@Data
public class SampleOrderCreateDTO {

    /** 客户ID（必填） */
    @NotNull(message = "客户不能为空")
    private Long customerId;

    /** 来源类型：QUOTATION / SALES_ORDER；无来源时留空 */
    private String sourceType;

    /** 来源单号快照；与来源类型同时提供 */
    private String sourceNo;

    /** 单个打样产品；省略或空列表时兼容从单产品报价单带入。 */
    @Valid
    @Size(max = 1, message = "样品单只能关联一个产品")
    private List<Item> items;

    /** 期望交样日期 yyyy-MM-dd（可选，默认继承报价单交期） */
    private String deliveryDate;

    /** 联系人（可选，默认带出客户/报价单联系人） */
    private String contactPerson;

    /** 联系电话 */
    private String contactPhone;

    /** 技术要求（工程打样要求，传承打样工作台） */
    private String techRequirement;

    /** 备注 */
    private String remark;

    @Data
    public static class Item {
        private Long productId;

        /** 来源销售订单明细ID（SALES_ORDER 来源批量打样时由服务端带出，用于幂等防重）。 */
        private Long sourceItemId;

        @NotBlank(message = "产品编码不能为空")
        private String productCode;

        @NotBlank(message = "产品名称不能为空")
        private String productName;

        @NotNull(message = "产品数量不能为空")
        @Positive(message = "打样数量必须大于0")
        private Integer quantity;

        private String unit;
        /** 来源订单的规格/客户物料号快照。 */
        private String specification;
        private String customerMaterialNo;

        /** 行内新建产品的完整草稿（非表字段；保存时复用产品管理新增入口建档，dev-20261216-035） */
        @Valid
        private com.jjx.product.domain.dto.ProductDTO productDraft;

        /** 现场新建产品的编码参数（productId 为空时，后端据此自动建档写入 product.spec_json） */
        private String serialNo;
        private String panelType;
        private String panelFeature;
        private String circuitType;
        private String circuitFeature;
    }

    /** 随样品单保存提交的附件，仅承载入参，落定由保存流程处理（dev-20261017-002）。 */
    @Schema(description = "样品单附件（可选，整单级及产品级）")
    private List<SampleAttachmentDTO> attachments;

    /** 附件 + 产品归属上下文（与报价侧 QuotationAttachmentDTO 同形状）。 */
    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class SampleAttachmentDTO extends AttachmentBindDTO {
        @Schema(description = "产品ID（可选，附件归属关联键）")
        private Long productId;

        @Schema(description = "产品编码（可选，未建档产品的上下文信息）")
        private String productCode;
    }
}
