package com.jjx.production.domain.dto;

import com.jjx.common.exception.BusinessException;
import java.util.*;

/** 只接收本次开工说明及证据身份；时间与操作人由服务端生成。 */
public record ProductionStartDTO(String remark, List<Long> attachmentIds, List<Long> attachmentRefIds) {
    public ProductionStartDTO {
        remark = remark == null ? "" : remark.trim();
        if (remark.length() > 500) throw new BusinessException("开始备注最多500字");
        attachmentIds = ids(attachmentIds);
        attachmentRefIds = ids(attachmentRefIds);
    }
    public static ProductionStartDTO empty() { return new ProductionStartDTO("", null, null); }
    public ProductionStartDTO withLegacyAttachments(String raw) {
        if (raw == null || raw.isBlank()) return this;
        var values = new ArrayList<>(attachmentIds);
        try { for (String value : raw.split(",", -1)) values.add(Long.valueOf(value.trim())); }
        catch (NumberFormatException e) { throw new BusinessException("开工附件编号格式错误"); }
        return new ProductionStartDTO(remark, values, attachmentRefIds);
    }
    private static List<Long> ids(List<Long> values) {
        if (values == null) return List.of();
        if (values.size() > 100 || values.stream().anyMatch(id -> id == null || id <= 0))
            throw new BusinessException("开工证据最多100个且编号必须有效");
        return values.stream().distinct().toList();
    }
}
