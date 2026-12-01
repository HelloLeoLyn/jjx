package com.jjx.engineering.printing.artwork;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record ArtworkView(long artworkId, String artworkNo, String name, String purpose, String family,
                          String setCode, Long sampleOrderId, Long defaultVersionId, int revision,
                          List<Long> productIds, List<Version> versions, List<Film> films, String productsText) {
    public record Version(long versionId, String versionNo, String status, Long drawingFileId,
                          String technicalSpec, String designerId, String approvedBy, LocalDateTime approvedTime,
                          String releasedBy, LocalDateTime releasedTime, int revision, String contentDigest, String contentAlgorithm, String drawingSha256, String drawingFileName, String drawingFileType, String stylesJson,
                          Long sourceVersionId,String sourceArtworkNo,String sourceVersionNo,String derivationReason) {
        /** 样式已存 print_style，只替换对外读取的样式 JSON，其余字段保持。 */
        public Version withStylesJson(String value) {
            return new Version(versionId, versionNo, status, drawingFileId, technicalSpec, designerId, approvedBy,
                approvedTime, releasedBy, releasedTime, revision, contentDigest, contentAlgorithm, drawingSha256,
                drawingFileName, drawingFileType, value, sourceVersionId, sourceArtworkNo, sourceVersionNo, derivationReason);
        }
    }
    public record Film(long filmId, long versionId, String filmNo, String location, String status,
                       String material, BigDecimal thicknessMm, String size, LocalDateTime outputTime,
                       LocalDateTime destroyTime, int revision, Long filmRequestId) {}
}
