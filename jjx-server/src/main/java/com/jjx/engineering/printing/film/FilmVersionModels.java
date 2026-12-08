package com.jjx.engineering.printing.film;

import java.util.List;

/** 产品菲林版本协议，dev-20261207-003。版本状态与素材样式状态分开。 */
public final class FilmVersionModels {
    private FilmVersionModels() {}
    public enum Status { DRAFT, PUBLISHED, SUPERSEDED }
    public record Master(long masterId, long productId, int revision) {}
    public record Version(long versionId, long masterId, int versionNo, Status status,
                          String contentSnapshot, int revision) {}
    public record Draft(Long sourceFilmId, List<Long> styleIds, Integer expectedRevision) {}
    public record Revision(Integer expectedRevision) {}
    /** 行级生效来源：POINTER=发布时按行写入；PUBLISHED_FALLBACK=无指针时回退当前已发布版本。 */
    public enum EffectiveSource { POINTER, PUBLISHED_FALLBACK }
    /** 读接口：按样式取当前生效版本，versionId/versionNo 供路线冻结使用。 */
    public record EffectiveVersion(long versionId, int versionNo, EffectiveSource source) {}
}
