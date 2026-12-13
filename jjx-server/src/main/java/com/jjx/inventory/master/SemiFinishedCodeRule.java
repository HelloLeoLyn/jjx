package com.jjx.inventory.master;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 半成品编码与名称规则（dev-20261213-021）。
 *
 * <p>半成品 = 机种 + 项目集合；项目集合不同即不同半成品，没有版本概念。
 * 编码与名称都只由「机种号 + 项目集合」决定，因此同一组合永远得到同一个编码，天然幂等。</p>
 */
public final class SemiFinishedCodeRule {

    public static final String PREFIX = "SFG-";
    private static final String SEPARATOR = "-";
    private static final String SP_PREFIX = "SP-";

    private SemiFinishedCodeRule() {
    }

    /**
     * 编码：{@code SFG-<机种号>-<项目码1>-<项目码2>…}，项目码取标准工序编码去掉 SP- 前缀。
     * 例：机种 GF-187 + 面板(SP-101)/面板隔片(SP-103) → {@code SFG-GF-187-101-103}。
     */
    public static String code(String machineModel, List<String> processCodes) {
        String model = requireMachineModel(machineModel);
        String body = processCodes == null ? "" : processCodes.stream()
                .map(SemiFinishedCodeRule::normalizeProcessCode)
                .collect(Collectors.joining(SEPARATOR));
        if (body.isBlank()) {
            throw new IllegalArgumentException("项目编码不能为空");
        }
        return PREFIX + model + SEPARATOR + body;
    }

    /**
     * 名称：{@code <机种号> <项目名+项目名>}。例：{@code GF-187 面板+面板隔片+防水框}。
     */
    public static String name(String machineModel, List<String> processNames) {
        String model = requireMachineModel(machineModel);
        String body = processNames == null ? "" : processNames.stream()
                .map(n -> n == null ? "" : n.trim())
                .filter(n -> !n.isEmpty())
                .collect(Collectors.joining("+"));
        if (body.isEmpty()) {
            throw new IllegalArgumentException("项目名称不能为空");
        }
        return model + " " + body;
    }

    static String normalizeProcessCode(String processCode) {
        if (processCode == null || processCode.isBlank()) {
            throw new IllegalArgumentException("项目编码不能为空");
        }
        String code = processCode.trim().toUpperCase();
        return code.startsWith(SP_PREFIX) ? code.substring(SP_PREFIX.length()) : code;
    }

    private static String requireMachineModel(String machineModel) {
        if (machineModel == null || machineModel.isBlank()) {
            throw new IllegalArgumentException("机种号不能为空");
        }
        return machineModel.trim();
    }
}
