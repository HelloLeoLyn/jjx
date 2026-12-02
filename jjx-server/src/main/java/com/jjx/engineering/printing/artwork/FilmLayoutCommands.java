package com.jjx.engineering.printing.artwork;

import java.math.BigDecimal;
import java.util.List;

/**
 * 菲林拼版与拆片命令（任务码 dev-20261201-005，编辑命令 dev-20261201-021）。
 * 校验集中在 FilmLayoutService，record 只承载入参，避免两套口径。
 */
public final class FilmLayoutCommands {
    private FilmLayoutCommands() {}

    /** 新建菲林号（拼版）：一个菲林号含多个图案。 */
    public record CreateFilm(String name, String remark, List<Long> artworkIds) {}

    /**
     * 编辑菲林号（dev-20261201-021）：改名称/备注/图案集合。
     * expectedRevision 与 print_film.lock_version 比对；图案增减由 Service 同步 print_film_pattern。
     */
    public record Update(String name, String remark, List<Long> artworkIds, int expectedRevision) {}

    /** 拆片：把一张实体片拆成若干子片，子片图案必须取自母片图案。 */
    public record Split(int expectedRevision, List<Child> children) {}

    /** 子片：不填编号时后端按序号生成；材质/厚度不填时继承母片。 */
    public record Child(String filmNo, String location, String size, String material,
                        BigDecimal thicknessMm, List<Long> artworkIds) {}
}
