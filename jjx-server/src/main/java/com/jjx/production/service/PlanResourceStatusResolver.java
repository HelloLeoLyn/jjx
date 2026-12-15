package com.jjx.production.service;

import com.jjx.production.enums.PlanKitStatusEnum;
import com.jjx.production.enums.PlanReserveStatusEnum;

import java.util.List;
import java.util.Map;

/** 生产计划资源状态唯一计算口径（dev-20261215-004），前后端只读同一组状态码。 */
public final class PlanResourceStatusResolver {

    private PlanResourceStatusResolver() {
    }

    public static PlanKitStatusEnum kitStatus(Integer shortageCount, String error) {
        if (hasText(error)) {
            return PlanKitStatusEnum.FAILED;
        }
        if (shortageCount == null) {
            return PlanKitStatusEnum.UNCHECKED;
        }
        return shortageCount > 0 ? PlanKitStatusEnum.SHORTAGE : PlanKitStatusEnum.READY;
    }

    public static PlanReserveStatusEnum stockStatus(List<Map<String, Object>> rows, String error) {
        if (hasText(error)) {
            return PlanReserveStatusEnum.FAILED;
        }
        if (rows == null || rows.isEmpty()) {
            return PlanReserveStatusEnum.UNOCCUPIED;
        }
        boolean real = false;
        boolean pending = false;
        for (Map<String, Object> row : rows) {
            Object type = row.get("reserveType");
            int value = type instanceof Number number ? number.intValue() : 1;
            if (value == 2) {
                pending = true;
            } else {
                real = true;
            }
        }
        if (real && pending) {
            return PlanReserveStatusEnum.PARTIAL;
        }
        return real ? PlanReserveStatusEnum.OCCUPIED : PlanReserveStatusEnum.UNOCCUPIED;
    }

    public static PlanReserveStatusEnum materialStatus(List<Map<String, Object>> rows, String error) {
        if (hasText(error)) {
            return PlanReserveStatusEnum.FAILED;
        }
        return rows == null || rows.isEmpty() ? PlanReserveStatusEnum.UNOCCUPIED : PlanReserveStatusEnum.OCCUPIED;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
