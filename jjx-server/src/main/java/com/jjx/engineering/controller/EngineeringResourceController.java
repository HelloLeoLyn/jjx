package com.jjx.engineering.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.Operation;
import com.jjx.common.core.result.Result;
import com.jjx.engineering.service.EngineeringResourceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/engineering/resources")
@RequiredArgsConstructor
public class EngineeringResourceController {
    private final EngineeringResourceService service;
    /** 存放位置候选读模型（任务码 dev-20261212-008）；与本类既有测试构造方式保持一致，用字段注入。 */
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.query.EngineeringStorageLocationQuery storageLocations;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.service.DieRegisterPlanner registerPlanner;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.service.DieRegisterImportService registerImporter;

    @GetMapping("/screen-frames") @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String,Object>> frames(@RequestParam(required=false) String keyword,@RequestParam(required=false) String status,
            @RequestParam(required=false) String frameNo,@RequestParam(required=false) String frameType,
            @RequestParam(required=false) String mesh,@RequestParam(required=false) String location,
            @RequestParam(required=false) String plateNo,@RequestParam(required=false) String content,
            @RequestParam(required=false) String productKeyword,
            @RequestParam(required=false) Integer pageNum,@RequestParam(required=false) Integer pageSize){
        return Result.success(service.pageFrames(keyword,status,frameNo,frameType,mesh,location,plateNo,content,productKeyword,pageNum,pageSize));}
    @GetMapping("/dies") @SaCheckPermission("engineering:die-resource:view")
    public Result<Map<String,Object>> dies(@RequestParam(required=false) String keyword,@RequestParam(required=false) String status,
            @RequestParam(required=false) Boolean onlyBorrowed,@RequestParam(required=false) Boolean effective,@RequestParam(required=false) String setCondition,
            @RequestParam(required=false) Integer pageNum,@RequestParam(required=false) Integer pageSize){
        return Result.success(service.pageDies(keyword,status,onlyBorrowed,effective,setCondition,pageNum,pageSize));}
    @PostMapping("/dies") @SaCheckPermission("engineering:resource:edit")
    public Result<Long> saveDie(@RequestBody Map<String,Object> body){return Result.success(service.saveDie(body));}
    @Operation(summary = "刀模手动关联已建档产品")
    @PostMapping("/dies/{id}/products") @SaCheckPermission("engineering:resource:edit")
    public Result<Void> associateDieProducts(@PathVariable Long id,@RequestBody Map<String,Object> body){service.associateDieProducts(id,body);return Result.success();}
    @Operation(summary = "解除刀模与产品的关联（机种号保留）")
    @PostMapping("/dies/{id}/products/{productId}/unlink") @SaCheckPermission("engineering:resource:edit")
    public Result<Void> unlinkDieProduct(@PathVariable Long id,@PathVariable Long productId){service.unlinkDieProduct(id,productId);return Result.success();}
    @PostMapping("/dies/{id}/actions") @SaCheckPermission("engineering:resource:maintain")
    public Result<Long> dieAction(@PathVariable Long id,@RequestBody Map<String,Object> body){return Result.success(service.actOnDie(id,body));}

    @Operation(summary = "导出刀模台账")
    @SaCheckPermission("engineering:die-resource:view")
    @GetMapping("/dies/export")
    public void exportDies(@RequestParam(required=false) String keyword,
                           @RequestParam(required=false) String status,
                           @RequestParam(required=false) Boolean onlyBorrowed,
                           @RequestParam(required=false) String setCondition,
                           jakarta.servlet.http.HttpServletResponse response) {
        service.exportDies(keyword, status, onlyBorrowed, setCondition, response);
    }

    @GetMapping("/dies/{id}/usages") @SaCheckPermission("engineering:die-resource:view")
    public Result<List<Map<String,Object>>> dieUsages(@PathVariable Long id){return Result.success(service.dieUsages(id));}
    @PostMapping("/dies/{id}/usages") @SaCheckPermission("engineering:resource:maintain")
    public Result<Long> borrowDie(@PathVariable Long id,@RequestBody Map<String,Object> body){return Result.success(service.borrowDie(id,body));}
    @PostMapping("/die-usages/{usageId}/return") @SaCheckPermission("engineering:resource:maintain")
    public Result<Void> returnDie(@PathVariable Long usageId,@RequestBody(required=false) Map<String,Object> body){service.returnDie(usageId,body==null?Map.of():body);return Result.success();}

    @Operation(summary = "下载刀模导入模板")
    @SaCheckPermission("engineering:die:import")
    @GetMapping("/dies/import-template")
    public void dieImportTemplate(jakarta.servlet.http.HttpServletResponse response) {
        com.jjx.common.utils.ExcelUtils.downloadTemplate(response, com.jjx.engineering.domain.dto.DieImportDTO.class, "刀模导入模板");
    }

    @Operation(summary = "导入刀模（按刀模编号 upsert）")
    @SaCheckPermission("engineering:die:import")
    @PostMapping("/dies/import")
    public Result<Map<String,Object>> importDies(org.springframework.web.multipart.MultipartFile file) throws Exception {
        List<com.jjx.engineering.domain.dto.DieImportDTO> rows =
                com.jjx.common.utils.ExcelUtils.importExcel(file, com.jjx.engineering.domain.dto.DieImportDTO.class);
        return Result.success(service.importDies(rows));
    }

    @Operation(summary = "存放登记表预演/导入（独立入口，保留标准模板导入）")
    @SaCheckPermission("engineering:die:import")
    @PostMapping("/dies/import-register")
    public Result<Map<String,Object>> importRegister(@RequestParam org.springframework.web.multipart.MultipartFile file,
            @RequestParam(defaultValue="true") boolean preview) throws Exception {
        try(var input=file.getInputStream()) {
            var plan=registerPlanner.read(input);
            return Result.success(preview?plan.summary():registerImporter.apply(plan,false,com.jjx.system.utils.SecurityUtils.getUsername()));
        }
    }

    /** 网框最近使用的存放位置（任务码 dev-20261212-008）：单表 distinct，最近使用倒序，最多 20 条。 */
    @Operation(summary = "网框最近使用的存放位置")
    @GetMapping("/screen-frames/locations") @SaCheckPermission("engineering:screen-resource:view")
    public Result<List<String>> recentFrameLocations(@RequestParam(defaultValue="20") int limit){
        return Result.success(storageLocations.recentScreenFrameLocations(limit));}

    /** 刀模最近使用的存放位置（任务码 dev-20261212-008）。 */
    @Operation(summary = "刀模最近使用的存放位置")
    @GetMapping("/dies/locations") @SaCheckPermission("engineering:die-resource:view")
    public Result<List<String>> recentDieLocations(@RequestParam(defaultValue="20") int limit){
        return Result.success(storageLocations.recentDieLocations(limit));}

    /** 刀模库位选择器使用的刀模仓ID（WH-DIE）；查看或编辑刀模权限均可取。 */
    @Operation(summary = "刀模库位选择器使用的刀模仓")
    @GetMapping("/dies/location-warehouse")
    @SaCheckPermission(value={"engineering:die-resource:view","engineering:resource:edit"},mode=SaMode.OR)
    public Result<Long> dieLocationWarehouse(){
        return Result.success(storageLocations.dieWarehouseId());}

    /** 刀模库位选择器：WH-DIE 启用末级位远程搜索（工程权限，不依赖库存库位查看权限）。 */
    @Operation(summary = "刀模库位选择器：WH-DIE 启用末级位搜索")
    @GetMapping("/dies/location-leaves")
    @SaCheckPermission(value={"engineering:die-resource:view","engineering:resource:edit"},mode=SaMode.OR)
    public Result<List<com.jjx.engineering.query.EngineeringStorageLocationQuery.LocationRef>> dieLocationLeaves(
            @RequestParam(required=false) String keyword,
            @RequestParam(required=false, defaultValue="50") Integer limit){
        return Result.success(storageLocations.dieLeaves(keyword,limit));}

    /** 刀模库位选择器：已选库位回显（仅 WH-DIE 内）。 */
    @Operation(summary = "刀模库位选择器：回显已选库位")
    @GetMapping("/dies/location-leaves/{locationId}")
    @SaCheckPermission(value={"engineering:die-resource:view","engineering:resource:edit"},mode=SaMode.OR)
    public Result<com.jjx.engineering.query.EngineeringStorageLocationQuery.LocationRef> dieLocationLeaf(
            @PathVariable Long locationId){
        return Result.success(storageLocations.dieLocation(locationId));}

    @GetMapping("/{type}/by-product/{productId}") @SaCheckPermission(value={"engineering:die-resource:view","engineering:screen-resource:view"},mode=SaMode.OR)
    public Result<List<Map<String,Object>>> resourcesByProduct(@PathVariable String type,@PathVariable Long productId){return Result.success(service.resourcesByProduct(type,productId));}
    @GetMapping("/{type}/{id}/products") @SaCheckPermission(value={"engineering:die-resource:view","engineering:screen-resource:view"},mode=SaMode.OR)
    public Result<List<Map<String,Object>>> products(@PathVariable String type,@PathVariable Long id){return Result.success(service.products(type,id));}
    @PutMapping("/{type}/{id}/products") @SaCheckPermission("engineering:resource:edit")
    public Result<Void> replaceProducts(@PathVariable String type,@PathVariable Long id,@RequestBody Map<String,Object> body){service.replaceProducts(type,id,body);return Result.success();}
    @GetMapping("/{type}/{id}/maintenance") @SaCheckPermission(value={"engineering:die-resource:view","engineering:screen-resource:view"},mode=SaMode.OR)
    public Result<List<Map<String,Object>>> maintenance(@PathVariable String type,@PathVariable Long id){return Result.success(service.maintenance(type,id));}
}
