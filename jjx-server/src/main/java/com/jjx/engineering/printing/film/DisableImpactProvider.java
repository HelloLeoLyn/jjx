package com.jjx.engineering.printing.film;

import java.util.*;

/** 停用影响扩展点：每个提供者负责自己的对象，不在协调器硬编码对象类型。 */
public interface DisableImpactProvider {
    String type();

    String label();

    default int order() {
        return 10;
    }

    List<Map<String, Object>> preview(DisableImpactCoordinator.Source source);

    default void lock(DisableImpactCoordinator.Source source, List<Map<String, Object>> rows) {}

    default void validate(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item) {}

    default void validate(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item,
            Map<String, DisableImpactCoordinator.Item> choices) {
        validate(source, row, item);
    }

    default Map<String, Object> apply(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item,
            String user) {
        return row;
    }
}
