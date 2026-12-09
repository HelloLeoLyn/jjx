package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class InkBatchCommands {
    private InkBatchCommands() {}
    public record Material(Long materialId, String name, BigDecimal weight) {}
    /** 来源类型：生产工单 / 作业规范 / 手工备货试调。 */
    public enum SourceType { PRODUCTION_ORDER, WORK_SPEC, MANUAL }

    /** tankNo 即「油墨位置」；调配单号由服务端创建时生成，入参不接收。 */
    public record Save(String tankNo, String colorNo, String colorSample, String colorSampleNote, String machineType,
                       Long productId, SourceType sourceType, Long sourceId, String sourceNo, String sourceProcess,
                       String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                       InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials) {}
}
