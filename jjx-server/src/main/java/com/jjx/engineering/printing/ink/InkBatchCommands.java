package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class InkBatchCommands {
    private InkBatchCommands() {}
    public record Material(Long materialId, String name, BigDecimal weight) {}
    /** 来源类型：生产工单 / 作业规范 / 手工备货试调。 */
    public enum SourceType { PRODUCTION_ORDER, WORK_SPEC, MANUAL }
    /** 撤销调配：必须带原因；只允许未领用且原料出库可红冲的可用批次。 */
    public record Cancel(String reason) {}

    /**
     * tankNo 保留为兼容读取/双写字段；locationId 是油墨位置权威引用（inventory_storage_location.location_id）。
     * 调配单号由服务端创建时生成，入参不接收。
     * dev-20261213-023：purpose（用途）与 plannedGrams（计划调墨量）只写入 content_json，不新增列；
     * 老调用方可不传，缺省为空。
     */
    public record Save(String tankNo, String colorNo, String colorSample, String colorSampleNote, String machineType,
                       Long productId, SourceType sourceType, Long sourceId, String sourceNo, String sourceProcess,
                       String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                       InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials,
                       String purpose, BigDecimal plannedGrams, Long locationId, Integer slotNo) {
        /** 兼容未传小格号的历史调用；slotNo 为空表示占用整格。 */
        public Save(String tankNo, String colorNo, String colorSample, String colorSampleNote, String machineType,
                    Long productId, SourceType sourceType, Long sourceId, String sourceNo, String sourceProcess,
                    String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                    InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials,
                    String purpose, BigDecimal plannedGrams, Long locationId) {
            this(tankNo, colorNo, colorSample, colorSampleNote, machineType, productId, sourceType, sourceId, sourceNo,
                    sourceProcess, solvent, worker, mixedDate, remainingGrams, status, expectedRevision, reason,
                    materials, purpose, plannedGrams, locationId, null);
        }
        /** 兼容未传位置ID的历史调用（旧单测/夹具）；服务层仍会按 tankNo 解析并写 location_id。 */
        public Save(String tankNo, String colorNo, String colorSample, String colorSampleNote, String machineType,
                    Long productId, SourceType sourceType, Long sourceId, String sourceNo, String sourceProcess,
                    String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                    InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials,
                    String purpose, BigDecimal plannedGrams) {
            this(tankNo, colorNo, colorSample, colorSampleNote, machineType, productId, sourceType, sourceId, sourceNo,
                    sourceProcess, solvent, worker, mixedDate, remainingGrams, status, expectedRevision, reason,
                    materials, purpose, plannedGrams, null, null);
        }
        /** 兼容未传用途/计划量/位置ID的历史调用（合并调墨旧入口、老测试夹具）。 */
        public Save(String tankNo, String colorNo, String colorSample, String colorSampleNote, String machineType,
                    Long productId, SourceType sourceType, Long sourceId, String sourceNo, String sourceProcess,
                    String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                    InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials) {
            this(tankNo, colorNo, colorSample, colorSampleNote, machineType, productId, sourceType, sourceId, sourceNo,
                    sourceProcess, solvent, worker, mixedDate, remainingGrams, status, expectedRevision, reason,
                    materials, null, null, null, null);
        }
    }
}
