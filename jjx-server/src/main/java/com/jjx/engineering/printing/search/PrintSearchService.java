package com.jjx.engineering.printing.search;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** 印刷资源统一搜索服务（只读，dev-20261125-011）。 */
@Service
@RequiredArgsConstructor
public class PrintSearchService {

    private final PrintSearchQuery repository;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.production.printing.PrintUseService printUse;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmEngineeringService filmBindings;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.film.FilmPlateService filmPlates;
    @org.springframework.beans.factory.annotation.Autowired private com.jjx.engineering.printing.screen.ScreenService screens;

    public IPage<PrintSearchRow> search(PrintSearchOption option) {
        if (option == null || !StringUtils.hasText(option.getQ())) {
            return new Page<>(safe(option == null ? null : option.getPageNum(), 1),
                    safe(option == null ? null : option.getPageSize(), 10));
        }
        if ("PRODUCTION".equalsIgnoreCase(option.getScene())
                && option.getSpecVersionId() == null && option.getRoutingItemId() == null
                && option.getExecutionId() == null) {
            throw new BusinessException("生产场景搜索需携带所属上下文");
        }
        List<String> tokens = tokenize(option.getQ());
        if("PRODUCTION".equalsIgnoreCase(option.getScene()) && printUse!=null) {
            var plan=option.getExecutionId()!=null?printUse.requireExecutionPlan(option.getExecutionId()):printUse.requirePlan(option.getSpecVersionId(),option.getRoutingItemId());
            if(plan.filmId()!=null) {
                var snapshot=filmBindings.frozen(plan.filmId(),plan.filmStyleJson());
                var candidates=filmPlates.candidates(snapshot,screens.validateRequirements(plan.requirements()));
                var rows=new ArrayList<PrintSearchRow>();
                for(var candidate:candidates) {
                    String text=Objects.toString(candidate.get("plateNo"),"")+" "+Objects.toString(candidate.get("frameNo"),"")+" "+snapshot.path("filmNo").asText();
                    if(!tokens.stream().allMatch(token->text.toLowerCase().contains(token.toLowerCase())))continue;
                    var row=new PrintSearchRow();row.setModel("FILM");row.setFilmId(plan.filmId());row.setFilmNo(snapshot.path("filmNo").asText());
                    row.setPlateId(((Number)candidate.get("plateId")).longValue());row.setPlateNo(Objects.toString(candidate.get("plateNo"),""));
                    row.setFrameId(((Number)candidate.get("frameId")).longValue());row.setFrameNo(Objects.toString(candidate.get("frameNo"),""));
                    row.setSourcesJson(Objects.toString(candidate.get("sourcesJson"),null));row.setAvailability(true);row.setDisplayName(text);rows.add(row);
                }
                var page=new Page<PrintSearchRow>(safe(option.getPageNum(),1),Math.min(safe(option.getPageSize(),10),100));page.setTotal(rows.size());
                int from=(int)Math.min(rows.size(),(page.getCurrent()-1)*page.getSize()),to=(int)Math.min(rows.size(),from+page.getSize());
                page.setRecords(rows.subList(from,to));return page;
            }
        }
        if ("PRODUCTION".equalsIgnoreCase(option.getScene()))
            throw new BusinessException(422,"该规范使用历史印刷绑定，请在工艺路线重新绑定菲林并发布规范");
        if ("PLATE".equalsIgnoreCase(option.getScene()))
            return repository.plates(tokens,safe(option.getPageNum(),1),Math.min(safe(option.getPageSize(),10),100));
        if (StringUtils.hasText(option.getScene()) && !"FRAME".equalsIgnoreCase(option.getScene()))
            throw new BusinessException(422,"请使用菲林档案与样式选择器重新绑定");
        return repository.frames(tokens,safe(option.getPageNum(),1),Math.min(safe(option.getPageSize(),10),100));
    }

    /** 现用网版资料；历史快照由客户端直接展示，不用当前资料覆盖历史。 */
    public PrintSearchRow plateDetails(long id) {
        var row=repository.plate(id);
        if(row==null)throw new BusinessException(404,"现用网版不存在；历史绑定请从工艺路线重新选择菲林");
        return row;
    }
    public IPage<PrintSearchRow> platesByStyle(long versionId,String styleNo,Integer pageNum,Integer pageSize) {
        throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();
    }
    public PrintSearchRow plate(long plateId) {
        throw com.jjx.engineering.printing.LegacyPrintingRetirement.error();
    }
    private static List<String> tokenize(String q) {
        return Arrays.stream(q.trim().split("\\s+")).filter(StringUtils::hasText).limit(8).toList();
    }
    private static long safe(Integer value,long fallback) {return value==null || value<1?fallback:value;}
}
