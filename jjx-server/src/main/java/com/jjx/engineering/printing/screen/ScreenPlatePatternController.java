package com.jjx.engineering.printing.screen;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.*;
/** 旧地址的轻量兼容响应，不实例化旧模型服务，也不访问旧表。 */
@RestController
@RequestMapping("/engineering/printing")
public class ScreenPlatePatternController {
    @GetMapping("/screen-plates/{plateId}/patterns")
    @SaCheckPermission("engineering:screen-resource:view")
    public void retired0() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/screen-plates/{plateId}/patterns")
    @SaCheckPermission("engineering:resource:edit")
    public void retired1() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/screen-plates/usable")
    @SaCheckPermission("engineering:screen-resource:view")
    public void retired2() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
}
