package com.jjx.engineering.printing.screen;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
class ScreenRepository {
    private final JdbcTemplate db;

    // 调用方必须经仓储方法访问目标对象的依赖，不能读取Spring代理实例上的字段。
    public int update(String sql, Object... args) {
        return db.update(sql, args);
    }

    public List<Map<String,Object>> queryForList(String sql, Object... args) {
        return db.queryForList(sql, args);
    }

    public <T> List<T> queryForList(String sql, Class<T> type, Object... args) {
        return db.queryForList(sql, type, args);
    }

    Map<String,Object> one(String sql, Object... args) {
        var rows = db.queryForList(sql, args);
        if (rows.isEmpty()) throw new BusinessException(404, "印刷资源不存在");
        return rows.getFirst();
    }

    boolean exists(String sql, Object... args) {
        return !db.queryForList(sql, args).isEmpty();
    }

    long insertedId() {
        return db.queryForObject("select last_insert_id()", Long.class);
    }
    long createPlate(Long frameId,String plateNo,Long versionId,Long copyId,Long stretchId,String position,
                     String operator,String sources,String layout) {
        db.update("""
            INSERT INTO engineering_screen_plate(frame_id,plate_no,version_id,film_copy_id,stretch_id,position,
                status,v2_registered,create_by,sources_json,layout) VALUES(?,?,?,?,?,?,'PENDING',1,?,?,?)
            """,frameId,plateNo,versionId,copyId,stretchId,position,operator,sources,layout);
        return insertedId();
    }

    Map<String,Object> frame(long id, boolean lock) {
        return one("""
            select frame_id frameId,frame_no frameNo,frame_type frameType,location,status,revision,remark,frame_series frameSeries
            from engineering_screen_frame where frame_id=? and v2_registered=1 and del_flag='0'
            """ + (lock ? " for update" : ""), id);
    }

    Map<String,Object> plate(long id, boolean lock) {
        return one("""
            select plate_id plateId,frame_id frameId,stretch_id stretchId,version_id versionId,
            film_copy_id filmId,plate_no plateNo,position,status,revision,released_by releasedBy,
            released_time releasedTime,washed_time washedTime,end_reason endReason,create_by createdBy,sources_json sourcesJson,layout
            from engineering_screen_plate where plate_id=? and v2_registered=1
            """ + (lock ? " for update" : ""), id);
    }

    /** P07/M1：新模型网框分页列表（只读，仅 v2_registered=1）。 */
    Map<String, Object> listFrames(String keyword, String status, int pageNum, int pageSize) {
        return listFrames(keyword,status,null,false,pageNum,pageSize);
    }

    Map<String,Object> listFrames(String keyword,String status,String plateStatus,boolean emptyOnly,int pageNum,int pageSize) {
        StringBuilder where = new StringBuilder(" WHERE f.v2_registered=1 AND f.del_flag='0'");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (f.frame_no LIKE ? OR f.frame_type LIKE ? OR f.location LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND f.status=?");
            args.add(status);
        }
        if(plateStatus!=null && !plateStatus.isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM engineering_screen_plate p WHERE p.occupied_frame_id=f.frame_id AND p.status=?)");
            args.add(plateStatus);
        }
        if(emptyOnly) where.append(" AND NOT EXISTS (SELECT 1 FROM engineering_screen_plate p WHERE p.occupied_frame_id=f.frame_id)");
        Integer total = db.queryForObject("SELECT COUNT(*) FROM engineering_screen_frame f" + where, Integer.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNum - 1) * pageSize);
        var rows = db.queryForList("""
            SELECT f.frame_id AS frameId, f.frame_no AS frameNo, f.frame_type AS frameType, f.location,
                   f.status, f.revision, f.remark,
                   s.mesh, s.stretch_id AS stretchId, s.tension_n_cm AS tensionNcm,
                   s.qualified, s.material AS stretchMaterial,
                   p.plate_id AS plateId, p.plate_no AS plateNo, p.status AS plateStatus,
                   p.sources_json AS sourcesJson, p.layout AS plateLayout,
                   p.released_by AS releasedBy, p.released_time AS releasedTime
            FROM engineering_screen_frame f
            LEFT JOIN print_frame_stretch s ON s.open_frame_id=f.frame_id
            LEFT JOIN engineering_screen_plate p ON p.occupied_frame_id=f.frame_id
            """ + where + " ORDER BY f.frame_no LIMIT ? OFFSET ?",
            pageArgs.toArray());
        for (var row : rows) {
            Map<String,Object> plate=null, stretch=null;
            if(row.get("plateId")!=null) {
                plate=new LinkedHashMap<>();
                for(String key:List.of("plateId","plateNo","frameId","sourcesJson","releasedBy","releasedTime")) plate.put(key,row.get(key));
                plate.put("status",row.get("plateStatus")); plate.put("layout",row.get("plateLayout"));
            }
            if(row.get("stretchId")!=null) {
                stretch=new LinkedHashMap<>();
                for(String key:List.of("stretchId","mesh","tensionNcm","qualified")) stretch.put(key,row.get(key));
                stretch.put("material",row.get("stretchMaterial"));
            }
            row.put("currentPlate",plate); row.put("currentStretch",stretch);
            for(String key:List.of("plateStatus","sourcesJson","plateLayout","releasedBy","releasedTime","tensionNcm","qualified","stretchMaterial")) row.remove(key);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", rows);
        result.put("total", total == null ? 0 : total);
        return result;
    }

    /** 状态和身份条件在此过滤；工艺参数由 ScreenService 的统一规则判断。 */
    List<Map<String,Object>> usablePlateCandidates(long versionId) {
        return usablePlateCandidates(List.of(versionId));
    }

    /** 一次只读本次齐套涉及的版本；按真实候选去重，参数规则仍归ScreenService。 */
    List<Map<String,Object>> usablePlateCandidates(List<Long> versionIds) {
        if(versionIds.isEmpty()) return List.of();
        var placeholders=String.join(",",java.util.Collections.nCopies(versionIds.size(),"?"));
        var args=new ArrayList<Object>(versionIds);args.addAll(versionIds);args.addAll(versionIds);
        return db.queryForList("""
            SELECT p.plate_id,p.version_id,p.sources_json,p.position,s.mesh,s.tension_n_cm
            FROM engineering_screen_plate p
            JOIN print_artwork_version v ON v.version_id=p.version_id AND v.status='RELEASED'
            JOIN engineering_screen_frame f ON f.frame_id=p.frame_id
            JOIN print_frame_stretch s ON s.stretch_id=p.stretch_id AND s.open_frame_id=f.frame_id
            WHERE (p.version_id IN (%s) OR EXISTS (
                SELECT 1 FROM JSON_TABLE(p.sources_json,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) selected_source
                WHERE selected_source.versionId IN (%s))
              OR EXISTS (
                SELECT 1 FROM engineering_screen_plate_pattern pp
                JOIN print_artwork_version pv ON pv.artwork_id=pp.artwork_id AND pv.status='RELEASED'
                WHERE pp.plate_id=p.plate_id AND pv.version_id IN (%s))) AND p.v2_registered=1 AND p.status='RELEASED'
              AND p.washed_time IS NULL AND p.occupied_frame_id=f.frame_id
              AND f.del_flag='0' AND f.v2_registered=1 AND f.status='READY'
              AND s.qualified=1 AND s.end_time IS NULL
              AND NOT EXISTS (SELECT 1 FROM JSON_TABLE(p.sources_json,'$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) src
                LEFT JOIN print_artwork_version sv ON sv.version_id=src.versionId WHERE sv.version_id IS NULL OR sv.status<>'RELEASED')
            """.formatted(placeholders,placeholders,placeholders), args.toArray());
    }

    /** 网版按图案覆盖对应的已发布版本（dev-20261201-022）：一张版可服务多个图案/版本。 */
    java.util.Map<Long,java.util.List<Long>> releasedVersionsOfPlates(java.util.Collection<Long> plateIds) {
        java.util.Map<Long,java.util.List<Long>> found=new java.util.HashMap<>();
        if(plateIds==null || plateIds.isEmpty()) return found;
        var placeholders=String.join(",",java.util.Collections.nCopies(plateIds.size(),"?"));
        for(var row:db.queryForList("""
            SELECT pp.plate_id AS plateId, pv.version_id AS versionId
            FROM engineering_screen_plate_pattern pp
            JOIN print_artwork_version pv ON pv.artwork_id=pp.artwork_id AND pv.status='RELEASED'
            WHERE pp.plate_id IN (""" + placeholders + ")",
                plateIds.toArray()))
            found.computeIfAbsent(((Number)row.get("plateId")).longValue(),key->new java.util.ArrayList<>())
                    .add(((Number)row.get("versionId")).longValue());
        return found;
    }

        boolean occupied(long frame) {
        return exists("select plate_id from engineering_screen_plate where occupied_frame_id=? for update", frame);
    }
}
