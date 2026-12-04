package com.jjx.engineering.printing.artwork;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.*;
/** 旧地址的轻量兼容响应，不实例化旧模型服务，也不访问旧表。 */
@RestController
@RequestMapping("/engineering/printing")
public class FilmRequestController {
    @GetMapping("/artworks/{artworkId}/film-requests")
    @SaCheckPermission("engineering:film:view")
    public void retired0() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @GetMapping("/film-requests/{requestId}/context")
    @SaCheckPermission("engineering:film:view")
    public void retired1() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/film-requests/reminders/daily")
    @SaCheckPermission("system:eventConfig:edit")
    public void retired2() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/film-layouts/{filmId}/film-requests")
    @SaCheckPermission("engineering:film:edit")
    public void retired3() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
    @PostMapping("/film-requests/{requestId}/receipts")
    @SaCheckPermission("engineering:film:edit")
    public void retired4() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
}
