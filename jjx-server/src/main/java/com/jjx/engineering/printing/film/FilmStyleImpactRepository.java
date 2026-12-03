package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 档案聚合内锁定关联和换绑；不跨聚合 JOIN。 */
@Repository
@RequiredArgsConstructor
public class FilmStyleImpactRepository {
    private final JdbcTemplate jdbc;

    void lock(Collection<Long> ids) {
        if (ids.isEmpty()) return;
        var sorted = new TreeSet<>(ids);
        jdbc.queryForList(
                "SELECT film_id FROM film WHERE film_id IN ("
                        + FilmQuery.marks(sorted.size())
                        + ") ORDER BY film_id FOR UPDATE",
                sorted.toArray());
        jdbc.queryForList(
                "SELECT film_id,style_id FROM film_style_rel WHERE film_id IN ("
                        + FilmQuery.marks(sorted.size())
                        + ") ORDER BY film_id,style_id FOR UPDATE",
                sorted.toArray());
    }

    void rebind(long filmId, long oldId, long target, String user) {
        if (jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", filmId, oldId)
                != 1) throw new BusinessException(409, "档案关联已变化，请刷新");
        jdbc.update(
                "INSERT INTO film_style_rel(film_id,style_id,create_by,create_time)"
                    + " VALUES(?,?,?,NOW(3))",
                filmId,
                target,
                user);
        jdbc.update(
                "UPDATE film SET lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE"
                    + " film_id=?",
                user,
                filmId);
    }
}
