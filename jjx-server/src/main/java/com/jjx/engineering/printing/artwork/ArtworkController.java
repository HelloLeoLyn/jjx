package com.jjx.engineering.printing.artwork;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.*;
/** 旧地址的轻量兼容响应，不实例化旧模型服务，也不访问旧表。 */
@RestController
@RequestMapping("/engineering/printing")
public class ArtworkController {
    @GetMapping("/artworks")
    @SaCheckPermission("engineering:film:view")
    public void retired0() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/artworks/{id}")
    @SaCheckPermission("engineering:film:view")
    public void retired1() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/versions/{id}/artwork-id")
    @SaCheckPermission("engineering:film:view")
    public void retired2() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/artworks")
    @SaCheckPermission("engineering:film:edit")
    public void retired3() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PutMapping("/artworks/{id}")
    @SaCheckPermission("engineering:film:edit")
    public void retired4() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/artworks/{id}/versions")
    @SaCheckPermission("engineering:film:edit")
    public void retired5() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/artworks/{id}/next-version")
    @SaCheckPermission("engineering:film:edit")
    public void retired6() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/revisions")
    @SaCheckPermission({"engineering:film:view","engineering:film:edit"})
    public void retired7() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/copies")
    @SaCheckPermission({"engineering:film:view","engineering:film:edit"})
    public void retired8() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PutMapping("/versions/{id}")
    @SaCheckPermission("engineering:film:edit")
    public void retired9() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/submit")
    @SaCheckPermission("engineering:film:submit")
    public void retired10() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/approve")
    @SaCheckPermission("engineering:film:approve")
    public void retired11() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/reject")
    @SaCheckPermission("engineering:film:reject")
    public void retired12() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/release")
    @SaCheckPermission("engineering:film:release")
    public void retired13() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/activate")
    @SaCheckPermission("engineering:film:release")
    public void retired14() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/versions/{id}/disable")
    @SaCheckPermission("engineering:film:disable")
    public void retired15() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/films/{id}/archive")
    @SaCheckPermission("engineering:film:archive")
    public void retired16() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/films/{id}/destroy")
    @SaCheckPermission("engineering:film:destroy")
    public void retired17() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/versions/{id}/impact")
    @SaCheckPermission("engineering:film:disable")
    public void retired18() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
}
