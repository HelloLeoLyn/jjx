package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.engineering.printing.screen.ScreenService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/engineering/printing")
@RequiredArgsConstructor
public class FilmEngineeringController {
    private final FilmEngineeringService bindings;
    private final FilmStyleBindingService styleBindings;
    private final FilmPlateService plates;
    private final FilmVersionService filmVersions;
    private final ScreenService screens;
    private final PrintChainService printChains;
    private final RoutePlateDemandService routeDemand;
    private final FilmInkHistoryQuery inkHistoryQuery;
    private final FilmRouteStyleService routeStyles;
    private final FilmStyleLibraryService styleLibrary;

    /** 色版库挑选（任务码 dev-20261209-011）：按色版号/名称/色号/产品分页查色版行，带真实状态与草稿改动标记；
     * productId 可选，用于按机种（来源产品）过滤，不传时保持跨产品查询（dev-20261218-012）。 */
    @GetMapping("/film-style-library")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> filmStyleLibrary(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) Long productId,
                                                       @RequestParam(required = false) Integer pageNum,
                                                       @RequestParam(required = false) Integer pageSize) {
        return Result.success(styleLibrary.page(keyword, productId, pageNum, pageSize));
    }

    /** 工艺路线印刷行选择器（dev-20261208-151）：仅本产品 ACTIVE、至少发布过的色版行；带行级生效版本 Vn。 */
    @GetMapping("/route-film-styles")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> routeFilmStyles(@RequestParam(required = false) Long productId,
                                                       @RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) Integer pageNum,
                                                       @RequestParam(required = false) Integer pageSize) {
        return Result.success(routeStyles.page(productId, keyword, pageNum, pageSize));
    }

    /** 印刷链选择器：一行 = 网版/菲林/样式，样式做主表分页（任务码 dev-20261203-020）。 */
    @GetMapping("/style-chains")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> styleChains(@RequestParam(required = false) Long productId,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) Integer pageNum,
                                                   @RequestParam(required = false) Integer pageSize) {
        return Result.success(printChains.page(productId, keyword, pageNum, pageSize));
    }
    @GetMapping("/film-plates")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String,Object>>> candidates(@RequestParam(required=false) Long filmId,@RequestParam String filmStyleJson,
                                                       @RequestParam(required=false) String requirements) {
        var binding = filmId != null && filmId > 0 ? bindings.frozen(filmId, filmStyleJson) : styleBindings.frozen(filmStyleJson);
        return Result.success(plates.candidates(binding,screens.validateRequirements(requirements)));
    }
    /** 待晒版汇总：当前已批准路线逐条重算缺口（任务码 dev-20261203-030）。 */
    @GetMapping("/route-plate-gaps")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String, Object>> routePlateGaps(@RequestParam(required = false) Long productId,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) Integer pageNum,
                                                      @RequestParam(required = false) Integer pageSize) {
        return Result.success(routeDemand.summary(productId, keyword, pageNum, pageSize));
    }

    /** 新建菲林录色号时带出该色号历史用过的油墨（只读，精确匹配，最多 5 条；任务码 dev-20261208-125）。 */
    @GetMapping("/film-ink-history")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String, Object>>> filmInkHistory(@RequestParam String colorNo) {
        return Result.success(inkHistoryQuery.recentByColor(colorNo, 5));
    }

    /** 按档案列出该档案的菲林版本，供菲林片页按版本 + 样式出片（只读）。 */
    @GetMapping("/films/{filmId}/film-versions")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String,Object>>> filmVersions(@PathVariable long filmId) {
        return Result.success(filmVersions.byFilm(filmId));
    }

    /** 实体片来源：以申请时冻结的版本快照为准，不让新版本改写历史样式与版本身份。 */
    @GetMapping("/film-copies/{copyId}/engineering")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String,Object>> copy(@PathVariable long copyId) {
        return Result.success(plates.copyDetail(copyId));
    }
}
