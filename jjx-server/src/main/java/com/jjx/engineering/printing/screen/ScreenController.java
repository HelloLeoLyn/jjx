package com.jjx.engineering.printing.screen;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class ScreenController {
    private final ScreenService service;
    private final ScreenView view;
    private final ScreenRepository repository;
    private final ScreenPlateQuery plateQuery;
    private final com.jjx.engineering.printing.film.FilmService films;
    private final com.jjx.engineering.printing.film.FilmStyleProductQuery products;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.artwork.PrintingResourceImpact resourceImpact;

    @ExceptionHandler(ScreenService.RevisionConflict.class)
    public Result<Map<String,Object>> revisionConflict(ScreenService.RevisionConflict error) {
        Result<Map<String,Object>> result = Result.error(error.getCode(),error.getMessage());
        result.setData(Map.of("reasonCode","REVISION_CHANGED","revision",error.revision));
        return result;
    }

    @GetMapping("/frames")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String, Object>> listFrames(@RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) String plateStatus,
                                                  @RequestParam(defaultValue="false") boolean emptyOnly,
                                                  @RequestParam(defaultValue = "1") int pageNum,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        int pn = Math.max(pageNum, 1);
        int ps = Math.min(Math.max(pageSize, 1), 200);
        Map<String, Object> result = repository.listFrames(keyword,status,plateStatus,emptyOnly,pn,ps);
        java.util.List<Map<String, Object>> currentPlates = new java.util.ArrayList<>();
        if (result.get("records") instanceof java.util.List<?> records) {
            for (Object record : records) {
                if (record instanceof Map<?, ?> row && row.get("currentPlate") instanceof Map<?, ?> plate) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> current = (Map<String, Object>) plate;
                    currentPlates.add(current);
                }
            }
        }
        plateQuery.enrichUsage(currentPlates);
        return Result.success(result);
    }

    @GetMapping("/frames/{id}")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String,Object>> getFrame(@PathVariable long id) {
        return Result.success(view.get(true,id));
    }

    @PostMapping("/frames")
    @SaCheckPermission("engineering:resource:edit")
    public Result<Map<String,Object>> createFrame(@RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,0,"create",command));
    }

    @PutMapping("/frames/{id}")
    @SaCheckPermission("engineering:resource:edit")
    public Result<Map<String,Object>> editFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"edit",command));
    }

    @PutMapping("/frames/{id}/remark")
    @SaCheckPermission("engineering:resource:edit")
    public Result<Map<String,Object>> editFrameRemark(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"remark",command));
    }

    @PostMapping("/frames/{id}/stretch")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> stretchFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"stretch",command));
    }

    @PostMapping("/frames/{id}/maintain")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> maintainFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"maintain",command));
    }

    @PostMapping("/frames/{id}/resume")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> resumeFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"resume",command));
    }

    @PostMapping("/frames/{id}/scrap")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> scrapFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"scrap",command));
    }

    @PostMapping("/frames/{id}/clean")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> cleanFrame(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(true,id,"clean",command));
    }

    /** film-center 网版列表（任务码 dev-20261208-149）：只读分页，按状态/关键字筛选。 */
    @GetMapping("/plates")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String,Object>> listPlates(@RequestParam(required = false) String keyword,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) Long productId,
                                                 @RequestParam(defaultValue = "CURRENT") String scope,
                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                 @RequestParam(defaultValue = "20") int pageSize) {
        int pn = Math.min(Math.max(pageNum, 1), 1000000);
        int ps = Math.min(Math.max(pageSize, 1), 200);
        return Result.success(plateQuery.listPlates(keyword, status, productId, scope, pn, ps));
    }

    /** 制版选择器读模型；制版权限即可读取候选，不要求额外菲林维护权限。 */
    @GetMapping("/screen-film-copies")
    @SaCheckPermission("engineering:screen-resource:make")
    public Result<Map<String,Object>> usableCopies(@RequestParam(required=false) String keyword,
            @RequestParam(defaultValue="1") int pageNum, @RequestParam(defaultValue="20") int pageSize) {
        return Result.success(films.copies(keyword, null, null, null, null, pageNum, pageSize, true));
    }

    @GetMapping("/screen-products")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String,Object>> products(@RequestParam(required=false) String keyword,
            @RequestParam(defaultValue="1") int pageNum, @RequestParam(defaultValue="20") int pageSize) {
        return Result.success(products.page(keyword, pageNum, pageSize));
    }

    @GetMapping("/screen-products/{id}")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<com.jjx.engineering.printing.film.FilmStyleProductQuery.ProductOption> product(@PathVariable long id) {
        return Result.success(products.get(id));
    }

    @GetMapping("/plates/{id}")
    @SaCheckPermission("engineering:screen-resource:view")
    public Result<Map<String,Object>> getPlate(@PathVariable long id) {
        var plate = view.get(false,id);
        plateQuery.enrich(java.util.List.of(plate));
        return Result.success(plate);
    }

    @PostMapping("/plates")
    @SaCheckPermission("engineering:screen-resource:make")
    public Result<Map<String,Object>> createPlate(@RequestBody ScreenCommands command) {
        return Result.success(service.execute(false,0,"create",command));
    }

    @PostMapping("/plates/{id}/release")
    @SaCheckPermission("engineering:screen-resource:release")
    public Result<Map<String,Object>> releasePlate(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(false,id,"release",command));
    }

    @PostMapping("/plates/{id}/fail")
    @SaCheckPermission("engineering:screen-resource:release")
    public Result<Map<String,Object>> failPlate(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(false,id,"fail",command));
    }

    @PostMapping("/plates/{id}/wash")
    @SaCheckPermission("engineering:screen-resource:wash")
    public Result<Map<String,Object>> washPlate(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(false,id,"wash",command));
    }

    @GetMapping("/plates/{id}/impact")
    @SaCheckPermission(value={"engineering:screen-resource:wash","engineering:resource:maintain"},mode=cn.dev33.satoken.annotation.SaMode.OR)
    public Result<Map<String,Object>> impact(@PathVariable long id){return Result.success(resourceImpact.plate(id));}

    @PostMapping("/plates/{id}/scrap")
    @SaCheckPermission("engineering:resource:maintain")
    public Result<Map<String,Object>> scrapPlate(@PathVariable long id, @RequestBody ScreenCommands command) {
        return Result.success(service.execute(false,id,"scrap",command));
    }
}
