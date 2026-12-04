package com.jjx.product.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.springframework.web.bind.annotation.*;
/** 旧地址的轻量兼容响应，不实例化旧模型服务，也不访问旧表。 */
@RestController
@RequestMapping("/engineering/printing/artworks")
public class FilmCreationController {
    @PostMapping("/with-initial-version")
    @SaCheckPermission("engineering:film:edit")
    public void retired0() {throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();}
}
