package com.jjx.engineering.printing.artwork;

import java.math.BigDecimal;
import java.util.List;

/**
 * 菲林拼版与拆片命令（任务码 dev-20261201-005）。
 * 校验集中在 FilmLayoutService，record 只承载入参，避免两套口径。
 */
public final class FilmLayoutCommands {
    private FilmLayoutCommands() {}

    /** 新建菲林号（拼版）：一个菲林号含多个图案。 */
    public record CreateFilm(String name, String remark, List<Long> artworkIds) {}

    /** 拆片：把一张实体片拆成若干子片，子片图案必须取自母片图案。 */
    public record Split(int expectedRevision, List<Child> children) {}

    /** 子片：不填编号时后端按序号生成；材质/厚度不填时继承母片。 */
    public record Child(String filmNo, String location, String size, String material,
                        BigDecimal thicknessMm, List<Long> artworkIds) {}
}
