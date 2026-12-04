package com.jjx.engineering.printing.artwork;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.*;
/** 旧地址的轻量兼容响应，不实例化旧模型服务，也不访问旧表。 */
@RestController
@RequestMapping("/engineering/printing")
public class FilmLayoutController {
    @GetMapping("/film-layouts")
    @SaCheckPermission("engineering:film:view")
    public void retired0() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/film-copies/{filmId}/patterns")
    @SaCheckPermission("engineering:film:view")
    public void retired1() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/film-layouts/{filmId}")
    @SaCheckPermission("engineering:film:view")
    public void retired2() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/film-layouts")
    @SaCheckPermission("engineering:film:edit")
    public void retired3() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PutMapping("/film-layouts/{filmId}")
    @SaCheckPermission("engineering:film:edit")
    public void retired4() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/film-copies/{filmId}/split")
    @SaCheckPermission("engineering:film:edit")
    public void retired5() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
}
