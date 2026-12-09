package com.jjx.engineering.printing.search;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 现用网版/网框只读模型：主表分页，跨聚合按主键批量 IN，无 JOIN。 */
@Repository
@RequiredArgsConstructor
public class PrintSearchQuery {
    private final JdbcTemplate jdbc;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FIELDS="plate_id,plate_no,frame_id,stretch_id,status AS plate_status,position,sources_json,layout,washed_time";
    private static final String MODERN="v2_registered=1 AND version_id IS NULL AND "
            +"JSON_UNQUOTE(JSON_EXTRACT(IF(JSON_VALID(sources_json),sources_json,'[]'),'$[0].model'))='FILM'";
    private static String marks(int count) {return String.join(",",Collections.nCopies(count,"?"));}
    public PrintSearchRow plate(long id) {
        var rows=jdbc.query("SELECT "+FIELDS+" FROM engineering_screen_plate WHERE plate_id=? AND "+MODERN,
                new BeanPropertyRowMapper<>(PrintSearchRow.class),id);
        if(rows.isEmpty())return null;
        enrich(rows);return rows.getFirst();
    }
    public Page<PrintSearchRow> plates(List<String> tokens,long current,long size) {
        var args=new ArrayList<Object>();
        StringBuilder where=new StringBuilder(" WHERE "+MODERN+" AND status='RELEASED' AND washed_time IS NULL");
        for(String token:tokens) {
            var frames=jdbc.queryForList("SELECT frame_id FROM engineering_screen_frame WHERE del_flag='0' AND frame_no LIKE ?",Long.class,"%"+token+"%");
            where.append(" AND (plate_no LIKE ? OR sources_json LIKE ?");
            args.add("%"+token+"%");args.add("%"+token+"%");
            if(!frames.isEmpty()) {where.append(" OR frame_id IN (").append(marks(frames.size())).append(")");args.addAll(frames);}
            where.append(")");
        }
        var page=new Page<PrintSearchRow>(current,size);
        page.setTotal(jdbc.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate"+where,Long.class,args.toArray()));
        args.add(size);args.add((current-1)*size);
        var rows=jdbc.query("SELECT "+FIELDS+" FROM engineering_screen_plate"+where+" ORDER BY plate_id DESC LIMIT ? OFFSET ?",
                new BeanPropertyRowMapper<>(PrintSearchRow.class),args.toArray());
        enrich(rows);page.setRecords(rows);return page;
    }
    public Page<PrintSearchRow> frames(List<String> tokens,long current,long size) {
        var args=new ArrayList<Object>();StringBuilder where=new StringBuilder(" WHERE del_flag='0'");
        for(String token:tokens) {where.append(" AND (frame_no LIKE ? OR frame_type LIKE ?)");args.add("%"+token+"%");args.add("%"+token+"%");}
        var page=new Page<PrintSearchRow>(current,size);
        page.setTotal(jdbc.queryForObject("SELECT COUNT(*) FROM engineering_screen_frame"+where,Long.class,args.toArray()));
        args.add(size);args.add((current-1)*size);
        page.setRecords(jdbc.query("SELECT frame_id,frame_no,status AS frame_status FROM engineering_screen_frame"+where+" ORDER BY frame_id DESC LIMIT ? OFFSET ?",
                new BeanPropertyRowMapper<>(PrintSearchRow.class),args.toArray()));
        for(var row:page.getRecords()) {row.setModel("FRAME");row.setDisplayName("网框 "+row.getFrameNo());row.setMatchedType("FRAME");row.setMatchedCode(row.getFrameNo());}
        return page;
    }
    private void enrich(List<PrintSearchRow> rows) {
        if(rows.isEmpty())return;
        var frameIds=rows.stream().map(PrintSearchRow::getFrameId).filter(Objects::nonNull).distinct().toList();
        var stretchIds=rows.stream().map(PrintSearchRow::getStretchId).filter(Objects::nonNull).distinct().toList();
        Map<Long,Map<String,Object>> frames=new HashMap<>(),stretches=new HashMap<>();
        if(!frameIds.isEmpty()) for(var row:jdbc.queryForList("SELECT frame_id,frame_no,status,del_flag FROM engineering_screen_frame WHERE frame_id IN ("+marks(frameIds.size())+")",frameIds.toArray()))
            frames.put(((Number)row.get("frame_id")).longValue(),row);
        if(!stretchIds.isEmpty()) for(var row:jdbc.queryForList("SELECT stretch_id,frame_id,stretch_time,material,mesh,tension_n_cm,qualified,end_time FROM print_frame_stretch WHERE stretch_id IN ("+marks(stretchIds.size())+")",stretchIds.toArray()))
            stretches.put(((Number)row.get("stretch_id")).longValue(),row);
        for(var row:rows) {
            row.setModel("FILM");var reasons=new ArrayList<String>();
            var frame=frames.get(row.getFrameId());var stretch=stretches.get(row.getStretchId());
            if(frame!=null) {row.setFrameNo(Objects.toString(frame.get("frame_no"),null));row.setFrameStatus(Objects.toString(frame.get("status"),null));}
            if(frame==null || !"READY".equals(row.getFrameStatus()) || !"0".equals(Objects.toString(frame.get("del_flag"),"")))reasons.add("FRAME_DISABLED");
            if(stretch==null)reasons.add("STRETCH_MISSING");
            else {
                row.setQualified(Boolean.TRUE.equals(stretch.get("qualified")) || Integer.valueOf(1).equals(stretch.get("qualified")));
                row.setStretchMaterial(Objects.toString(stretch.get("material"),null));
                if(stretch.get("stretch_time") instanceof java.sql.Timestamp time)row.setStretchTime(time.toLocalDateTime());
                if(stretch.get("mesh") instanceof Number n)row.setMesh(n.intValue());
                if(stretch.get("tension_n_cm") instanceof Number n)row.setTensionNCm(new java.math.BigDecimal(n.toString()));
                if(!Boolean.TRUE.equals(row.getQualified()) || stretch.get("end_time")!=null || !Objects.equals(row.getFrameId(),((Number)stretch.get("frame_id")).longValue()))reasons.add("STRETCH_UNQUALIFIED");
            }
            if(!"RELEASED".equals(row.getPlateStatus()) || row.getWashedTime()!=null)reasons.add("PLATE_NOT_RELEASED");
            row.setAvailability(reasons.isEmpty());row.setReasonCodes(reasons);row.setMatchedType("PLATE");row.setMatchedCode(row.getPlateNo());
            row.setDisplayName(row.getPlateNo()+" / 网框 "+Objects.toString(row.getFrameNo(),"未记录"));
        }
        fillStyleImages(rows);
    }

    /** 覆盖色版的色版图：从来源快照取 styleId，单表 IN 批量读 style.image_file_id，不改表结构。 */
    private void fillStyleImages(List<PrintSearchRow> rows) {
        Set<Long> allIds=new LinkedHashSet<>();
        for(var row:rows) allIds.addAll(styleIds(row.getSourcesJson()));
        if(allIds.isEmpty()) return;
        Map<Long,Long> images=new HashMap<>();
        jdbc.query("SELECT style_id,image_file_id FROM style WHERE style_id IN ("+marks(allIds.size())+")",rs->{
            Object file=rs.getObject(2);
            if(file!=null)images.put(rs.getLong(1),((Number)file).longValue());
        },allIds.toArray());
        for(var row:rows) {
            Map<Long,Long> own=new LinkedHashMap<>();
            for(Long styleId:styleIds(row.getSourcesJson())) {
                Long fileId=images.get(styleId);
                if(fileId!=null)own.put(styleId,fileId);
            }
            row.setStyleImages(own);
        }
    }

    private static List<Long> styleIds(String sourcesJson) {
        if(sourcesJson==null || sourcesJson.isBlank())return List.of();
        try {
            JsonNode sources=JSON.readTree(sourcesJson);
            if(!sources.isArray())return List.of();
            Set<Long> ids=new LinkedHashSet<>();
            for(JsonNode source:sources)
                for(JsonNode style:source.path("styles"))
                    if(style.path("styleId").isIntegralNumber() && style.path("styleId").asLong()>0)ids.add(style.path("styleId").asLong());
            return new ArrayList<>(ids);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            return List.of();
        }
    }
}
