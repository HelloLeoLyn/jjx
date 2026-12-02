package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class InkBatchCommands {
    private InkBatchCommands() {}
    public record Material(Long materialId, String name, BigDecimal weight) {}
    public record Save(String tankNo, String colorNo, String colorSample, String machineType,
                       String solvent, String worker, LocalDate mixedDate, BigDecimal remainingGrams,
                       InkBatchStatus status, Integer expectedRevision, String reason, List<Material> materials) {}
}
