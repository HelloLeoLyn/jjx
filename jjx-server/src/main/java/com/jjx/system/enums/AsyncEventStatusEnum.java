package com.jjx.system.enums;

import lombok.Getter;

import java.util.Arrays;

/**
 * 审核后处理等异步事件 outbox 状态（dev-20261215-003）。
 * <p>独立 worker 处理：待处理/处理中/成功/失败；失败达到重试上限后可人工重试。</p>
 */
@Getter
public enum AsyncEventStatusEnum {
    PENDING(0, "待处理"),
    PROCESSING(1, "处理中"),
    SUCCESS(2, "已完成"),
    FAILED(3, "失败");

    private final Integer value;
    private final String label;

    AsyncEventStatusEnum(Integer value, String label) {
        this.value = value;
        this.label = label;
    }

    public static AsyncEventStatusEnum getByValue(Integer value) {
        return Arrays.stream(values()).filter(item -> item.value.equals(value)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未知异步事件状态: " + value));
    }
}
