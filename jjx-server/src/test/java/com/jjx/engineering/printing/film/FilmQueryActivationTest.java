package com.jjx.engineering.printing.film;

import com.jjx.product.enums.ProductEnums;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FilmQueryActivationTest {
    private List<String> activationIssues(Object deleted) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FROM style WHERE style_id=?"), eq(11L)))
                .thenReturn(List.of(Map.of("name", "正面", "colorNo", "黑色", "mesh", 300,
                        "productId", 5L, "imageFileId", 88L)));
        when(jdbc.queryForList(contains("FROM product WHERE product_id=?"), eq(5L)))
                .thenReturn(List.of(Map.of("machine_model", "YL-001",
                        "product_status", ProductEnums.Status.RELEASED.getValue())));
        Map<String, Object> attachment = new HashMap<>();
        attachment.put("deleted", deleted);
        attachment.put("file_type", "image/png");
        attachment.put("upload_state", "BOUND");
        attachment.put("biz_type", "film-style");
        attachment.put("biz_id", 11L);
        when(jdbc.queryForList(contains("FROM sys_attachment WHERE id=?"), eq(88L)))
                .thenReturn(List.of(attachment));
        when(jdbc.queryForList(anyString(), eq(Long.class), eq(11L)))
                .thenReturn(List.of(21L));
        when(jdbc.queryForList(contains("FROM film WHERE film_id IN"), eq(21L)))
                .thenReturn(List.of(Map.of("status", "ACTIVE")));
        return new FilmQuery(jdbc).styleActivationIssues(11L);
    }

    @Test void activeImageAcceptsJdbcBooleanAndNumericZero() {
        assertTrue(activationIssues(false).isEmpty());
        assertTrue(activationIssues(0).isEmpty());
    }

    @Test void deletedOrUnknownImageStillBlocksActivation() {
        var invalid = List.of("样式图片无效，请重新上传");
        assertEquals(invalid, activationIssues(true));
        assertEquals(invalid, activationIssues(1));
        assertEquals(invalid, activationIssues(null));
    }
}
