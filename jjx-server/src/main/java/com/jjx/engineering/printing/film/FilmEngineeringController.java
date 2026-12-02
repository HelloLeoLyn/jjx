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
    private final FilmPlateService plates;
    private final FilmService films;
    private final ScreenService screens;
    @GetMapping("/film-plates")
    @SaCheckPermission("engineering:film:view")
    public Result<List<Map<String,Object>>> candidates(@RequestParam long filmId,@RequestParam String filmStyleJson,
                                                       @RequestParam(required=false) String requirements) {
        return Result.success(plates.candidates(bindings.frozen(filmId,filmStyleJson),screens.validateRequirements(requirements)));
    }
    @GetMapping("/film-copies/{copyId}/engineering")
    @SaCheckPermission("engineering:film:view")
    public Result<Map<String,Object>> copy(@PathVariable long copyId) {
        var copy=plates.copyDetail(copyId);
        var film=films.detail(((Number)copy.get("filmId")).longValue());
        var ids=new HashSet<>((List<?>)copy.get("styleIds"));
        var styles=((List<?>)film.get("styles")).stream().filter(value->value instanceof Map<?,?> row && ids.contains(((Number)row.get("styleId")).longValue())).toList();
        var result=new LinkedHashMap<>(copy);result.put("film",film);result.put("styles",styles);return Result.success(result);
    }
}
