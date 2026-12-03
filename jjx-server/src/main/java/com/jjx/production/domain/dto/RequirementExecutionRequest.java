package com.jjx.production.domain.dto;

import com.jjx.purchase.domain.dto.PurchaseOrderDTO;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RequirementExecutionRequest {
    @NotBlank @Size(max=80) private String actionKey;
    @NotBlank @Size(max=80) private String nodeKey;
    private ProductionOrderCreateDTO production;
    private PurchaseOrderDTO purchase;
}
