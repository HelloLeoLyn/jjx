package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;

/** 拆片所涉档案聚合写入；关联转移限定同聚合内表。 */
@Repository
@RequiredArgsConstructor
public class FilmSplitRepository {
    private final JdbcTemplate jdbc;

    long createChild(long parent, String no, FilmCommands.SplitChild input, String user) {
        var key = new GeneratedKeyHolder();
        jdbc.update(
                c -> {
                    var ps =
                            c.prepareStatement(
                                    "INSERT INTO"
                                        + " film(film_no,name,design_file_id,design_source_json,parent_film_id,status,create_by,create_time)"
                                        + " VALUES(?,?,?,?,?,?,?,NOW(3))",
                                    Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, no);
                    ps.setString(2, input.name());
                    ps.setObject(3, input.designFileId());
                    ps.setString(4, input.designSource());
                    ps.setLong(5, parent);
                    ps.setString(6, FilmService.STATUS_ACTIVE);
                    ps.setString(7, user);
                    return ps;
                },
                key);
        if (key.getKey() == null) throw new IllegalStateException("子档案未返回编号");
        long id = key.getKey().longValue();
        for (long style : input.styleIds()) {
            jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", parent, style);
            jdbc.update(
                    "INSERT INTO film_style_rel(film_id,style_id,create_by,create_time)"
                        + " VALUES(?,?,?,NOW(3))",
                    id,
                    style,
                    user);
        }
        return id;
    }
}
