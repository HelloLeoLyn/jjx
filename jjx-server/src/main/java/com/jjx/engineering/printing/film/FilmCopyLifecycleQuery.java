package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 生命周期读模型：均单表或批量IN组装，履历沿主键/父片/批次索引读取。 */
@Repository
@RequiredArgsConstructor
public class FilmCopyLifecycleQuery {
    private final JdbcTemplate jdbc;

    Map<String, Object> request(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT request_id AS requestId,request_no AS requestNo,biz_id AS"
                            + " filmId,quantity,status FROM biz_request WHERE request_id=? AND"
                            + " biz_type=?",
                        id,
                        FilmService.BIZ_TYPE);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Long> styleIds(long id) {
        return jdbc.queryForList(
                "SELECT style_id FROM film_copy_style WHERE copy_id=? ORDER BY style_id",
                Long.class,
                id);
    }

    Map<String, Object> copy(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,request_id AS"
                            + " requestId,parent_copy_id AS"
                            + " parentCopyId,status,location,size,material,thickness_mm AS"
                            + " thicknessMm,lock_version AS revision,design_file_id AS"
                            + " designFileId,film_version_id AS filmVersionId,content_snapshot AS"
                            + " contentSnapshot,received_time AS"
                            + " receivedTime,create_time AS createTime FROM film_copy WHERE"
                            + " copy_id=?",
                        id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Map<String, Object>> requestCopies(long requestId) {
        return jdbc.queryForList(
                "SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,request_id AS"
                    + " requestId,status,lock_version AS revision,content_snapshot AS"
                    + " contentSnapshot,location,received_time AS receivedTime FROM film_copy WHERE"
                    + " request_id=? ORDER BY copy_id",
                requestId);
    }

    List<Map<String, Object>> children(long id) {
        return jdbc.queryForList(
                "SELECT copy_id AS copyId,copy_no AS copyNo,status FROM film_copy WHERE"
                    + " parent_copy_id=? ORDER BY copy_id",
                id);
    }

    List<Map<String, Object>> events(long id) {
        return jdbc.queryForList(
                "SELECT maintenance_id AS eventId,action_type AS action,before_status AS"
                    + " beforeStatus,after_status AS afterStatus,description AS"
                    + " reason,operator,operate_time AS time,batch_request_id AS"
                    + " batchRequestId,result_snapshot AS snapshot FROM"
                    + " engineering_resource_maintenance WHERE resource_type=? AND resource_id=?"
                    + " ORDER BY operate_time,maintenance_id",
                "FILM_COPY",
                id);
    }

    Long requestId(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT request_id FROM film_copy WHERE copy_id=?", Long.class, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
