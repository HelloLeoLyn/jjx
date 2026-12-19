package com.jjx.inventory.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.location.InboundPlacementPreview;
import com.jjx.inventory.location.LocationPlacementService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/** 只读试放端点，不预占、不写库存；沿用原操作权限，不新增权限点。 */
@RestController
@RequestMapping("/inventory/storage-location/placement")
@RequiredArgsConstructor
public class PlacementPreviewController {
    private final LocationPlacementService placement;
    private final InboundPlacementPreview inbound;
    @PostMapping("/options")
    @SaCheckPermission(value={"inventory:storage-location:view","inventory:inbound:edit","inventory:transfer:add","inventory:transfer:edit"},mode=SaMode.OR)
    public Result<LocationPlacementService.OptionPage> options(@RequestBody LocationPlacementService.OptionRequest request){return Result.success(placement.options(request));}
    @PostMapping("/check")
    @SaCheckPermission(value={"inventory:inbound:edit","inventory:transfer:add","inventory:transfer:edit"},mode=SaMode.OR)
    public Result<LocationPlacementService.PlanCheck> check(@RequestBody List<LocationPlacementService.Incoming> rows){return Result.success(placement.check(rows));}
    @PostMapping("/inbound-preview")
    @SaCheckPermission(value={"inventory:inbound:view","inventory:inbound:edit"},mode=SaMode.OR)
    public Result<InboundPlacementPreview.Preview> inboundPreview(@RequestBody List<InboundPlacementPreview.Selection> rows){return Result.success(inbound.preview(rows));}
}
