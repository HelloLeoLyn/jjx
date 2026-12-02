package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Collection;

/** 档案聚合写模型的锁入口；主键锁身份，关联索引锁所选集合，不跨聚合 JOIN。 */
@Repository
@RequiredArgsConstructor
public class FilmEngineeringRepository {
    private final JdbcTemplate jdbc;
    void lock(long filmId, Collection<Long> films) {
        var found = jdbc.queryForList("SELECT film_id FROM film WHERE film_id=? FOR SHARE",Long.class,filmId);
        if (found.isEmpty()) throw new BusinessException(422,"菲林档案不存在");
        if (films.isEmpty()) throw new BusinessException(422,"菲林档案没有可用成员");
        jdbc.queryForList("SELECT film_id FROM film WHERE film_id IN ("+FilmQuery.marks(films.size())+") ORDER BY film_id FOR SHARE",films.toArray());
    }
    void lockStyles(Collection<Long> styles) {
        if (styles.isEmpty()) throw new BusinessException(422,"菲林档案没有样式");
        jdbc.queryForList("SELECT style_id FROM style WHERE style_id IN ("+FilmQuery.marks(styles.size())+") ORDER BY style_id FOR SHARE",styles.toArray());
    }
    void lockAssociations(Collection<Long> films) {
        jdbc.queryForList("SELECT film_id,style_id FROM film_style_rel WHERE film_id IN ("+FilmQuery.marks(films.size())+") ORDER BY film_id,style_id FOR SHARE",films.toArray());
    }
    void lockCopy(long id) {
        if(jdbc.queryForList("SELECT copy_id FROM film_copy WHERE copy_id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new BusinessException(422,"实体底片不存在");
        jdbc.queryForList("SELECT copy_id,style_id FROM film_copy_style WHERE copy_id=? FOR SHARE",id);
    }
}
