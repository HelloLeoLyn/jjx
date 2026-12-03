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

    private final PrintSearchRepository repository;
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
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if (tokens.isEmpty()) {
            return new Page<>(safe(option.getPageNum(), 1), safe(option.getPageSize(), 10));
        }
        Page<PrintSearchRow> page = new Page<>(safe(option.getPageNum(), 1), Math.min(safe(option.getPageSize(), 10), 100));
        boolean platesOnly = "PLATE".equalsIgnoreCase(option.getScene()) || "PRODUCTION".equalsIgnoreCase(option.getScene());
        boolean stylesOnly = "STYLE".equalsIgnoreCase(option.getScene());
        // 排名表达式含绑定参数，保留为子查询计数，避免分页优化器生成带 ORDER BY 的聚合。
        if (platesOnly || stylesOnly) page.setOptimizeCountSql(false);
        long total=0;
        if(!platesOnly && !stylesOnly) {
            total=repository.countSearch(tokens,option.getProductId());
            page.setSearchCount(false);
            if(total==0) return page;
        }
        IPage<PrintSearchRow> result = stylesOnly
                ? repository.searchStyles(page, tokens, option.getQ().trim(), option.getProductId(), option.getBoundVersionId(), option.getBoundStyleNo()) : platesOnly
                ? repository.searchPlates(page, tokens, option.getQ().trim(), option.getProductId())
                : repository.search(page, tokens, option.getQ().trim(), option.getProductId());
        List<PrintSearchRow> rows = result.getRecords();
        if(!platesOnly && !stylesOnly) {
            result.setTotal(total);
            var ids=rows.stream().map(PrintSearchRow::getArtworkId).filter(Objects::nonNull).distinct().toList();
            var products=new java.util.HashMap<Long,java.util.Map<String,Object>>();
            if(!ids.isEmpty()) for(var product:repository.productsForArtworks(ids)) products.put(((Number)product.get("artworkId")).longValue(),product);
            for(var row:rows) {
                var product=products.get(row.getArtworkId());
                if(product!=null) {row.setProductCode((String)product.get("productCode"));row.setProductName((String)product.get("productName"));}
            }
        }
        for (PrintSearchRow row : rows) {
            if (stylesOnly) {
                row.setDisplayName(row.getStyleName() + " / " + row.getArtworkNo() + " / " + row.getVersionNo() + " / " + (row.getPlateNo() == null ? "待关联网版" : row.getPlateNo()));
                row.setReasonCodes(Boolean.TRUE.equals(row.getAvailability()) ? List.of() : List.of("PLATE_NOT_USABLE"));
            } else if (platesOnly) annotatePlate(row);
            else annotate(row, tokens, option.getQ().trim());
        }
        return result;
    }

    /** 按「版本 + 样式号」查可用网版：两个参数都必填，结果只含当前可用网版。 */
    public IPage<PrintSearchRow> platesByStyle(long versionId, String styleNo, Integer pageNum, Integer pageSize) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        if (versionId <= 0) throw new BusinessException(422, "按样式查网版需指定版本");
        if (!StringUtils.hasText(styleNo)) throw new BusinessException(422, "按样式查网版需指定样式号");
        Page<PrintSearchRow> page = new Page<>(safe(pageNum, 1), Math.min(safe(pageSize, 20), 100));
        page.setOptimizeCountSql(false);
        IPage<PrintSearchRow> result = repository.searchPlatesByStyle(page, versionId, styleNo.trim());
        for (PrintSearchRow row : result.getRecords()) annotatePlate(row);
        return result;
    }

    public PrintSearchRow plate(long plateId) {
        com.jjx.engineering.printing.LegacyPrintingRetirement.reject();
        PrintSearchRow row = repository.plate(plateId);
        if (row == null) throw new BusinessException(404, "网版关联资料不存在");
        annotatePlate(row);
        return row;
    }

    private void annotatePlate(PrintSearchRow row) {
        row.setDisplayName(row.getPlateNo() + " / " + buildName(row)
                + " / 网框 " + row.getFrameNo());
        row.setMatchedType("PLATE");
        row.setMatchedCode(row.getPlateNo());
        row.setReasonCodes(Boolean.TRUE.equals(row.getAvailability()) ? List.of() : List.of("PLATE_NOT_USABLE"));
    }

    private void annotate(PrintSearchRow row, List<String> tokens, String q) {
        String token = tokens.get(0);
        row.setMatchedType(typeOf(row, token));
        row.setMatchedCode(codeOf(row, token));
        row.setDisplayName(buildName(row));
        List<String> reasons = new ArrayList<>();
        if (row.getVersionId() != null
                && !"PLATED".equalsIgnoreCase(Objects.toString(row.getVersionStatus(), ""))) {
            reasons.add("VERSION_NOT_READY");
        }
        if (row.getVersionId() == null && row.getFrameId() != null) {
            String frameStatus = Objects.toString(row.getFrameStatus(), "").toUpperCase();
            if ("SCRAPPED".equals(frameStatus) || "DISABLED".equals(frameStatus)
                    || "MAINTENANCE".equals(frameStatus) || "REPAIR".equals(frameStatus)) {
                reasons.add("FRAME_DISABLED");
            }
        }
        if ("DESTROYED".equalsIgnoreCase(Objects.toString(row.getFilmStatus(), ""))) {
            reasons.add("FILM_DESTROYED");
        }
        if (row.getFrameNo() != null && !"ACTIVE".equalsIgnoreCase(Objects.toString(row.getFrameStatus(), ""))) {
            reasons.add("FRAME_DISABLED");
        }
        if (Boolean.FALSE.equals(row.getQualified())) {
            reasons.add("STRETCH_UNQUALIFIED");
        }
        row.setReasonCodes(reasons);
        row.setAvailability(reasons.isEmpty());
    }

    private String buildName(PrintSearchRow row) {
        if (row.getArtworkNo() == null && row.getVersionNo() == null && row.getFrameNo() != null) {
            String mesh = row.getMesh() == null ? "" : " / " + row.getMesh() + "目";
            return "网框 " + row.getFrameNo() + mesh;
        }
        String code = Objects.toString(row.getArtworkNo(), "");
        String name = Objects.toString(row.getName(), "");
        String version = Objects.toString(row.getVersionNo(), "");
        StringBuilder sb = new StringBuilder();
        if (!code.isEmpty()) sb.append(code);
        if (!name.isEmpty()) sb.append(sb.length() > 0 ? " " : "").append(name);
        if (!version.isEmpty()) sb.append(sb.length() > 0 ? " / " : "").append(version);
        return sb.toString();
    }

    private String typeOf(PrintSearchRow row, String token) {
        if (contains(row.getArtworkNo(), token)) return "ARTWORK";
        if (contains(row.getFilmNo(), token)) return "FILM";
        if (contains(row.getPlateNo(), token)) return "PLATE";
        if (contains(row.getFrameNo(), token)) return "FRAME";
        if (contains(row.getProductCode(), token) || contains(row.getProductName(), token)) return "PRODUCT";
        return "VERSION";
    }

    private String codeOf(PrintSearchRow row, String token) {
        if (contains(row.getArtworkNo(), token)) return row.getArtworkNo();
        if (contains(row.getFilmNo(), token)) return row.getFilmNo();
        if (contains(row.getPlateNo(), token)) return row.getPlateNo();
        if (contains(row.getFrameNo(), token)) return row.getFrameNo();
        if (contains(row.getProductCode(), token)) return row.getProductCode();
        return row.getVersionNo();
    }

    private static boolean contains(String value, String token) {
        return value != null && value.toLowerCase().contains(token.toLowerCase());
    }

    private static List<String> tokenize(String q) {
        return Arrays.stream(q.trim().split("\\s+"))
                .filter(StringUtils::hasText)
                .limit(8)
                .toList();
    }

    private static long safe(Integer value, long fallback) {
        return value == null || value < 1 ? fallback : value;
    }
}
