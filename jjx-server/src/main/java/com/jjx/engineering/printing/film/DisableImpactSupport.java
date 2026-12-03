package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.*;
import com.jjx.common.exception.BusinessException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** 通用停用回执的JSON与指纹，不依赖任何业务对象服务。 */
final class DisableImpactSupport {
    private static final ObjectMapper JSON = new ObjectMapper();

    private DisableImpactSupport() {}

    static JsonNode parse(Object raw) {
        if (raw == null) return null;
        if (raw instanceof JsonNode node) return node;
        try {
            String text =
                    raw instanceof byte[] bytes
                            ? new String(bytes, StandardCharsets.UTF_8)
                            : raw.toString();
            return text.isBlank() ? null : JSON.readTree(text);
        } catch (Exception e) {
            return null;
        }
    }

    static String sha256(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new BusinessException("请求指纹计算失败");
        }
    }
}
