package com.jjx.product.query;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 打印预览读模型：按网框编号批量读取当前存放位置，仅查网框单表。 */
@Repository
@RequiredArgsConstructor
public class ScreenFrameLocationQuery {
    private final JdbcTemplate jdbc;

    public Map<String, String> locations(List<String> frameNos) {
        if (frameNos.isEmpty()) return Map.of();
        String marks = String.join(",", Collections.nCopies(frameNos.size(), "?"));
        Map<String, String> result = new LinkedHashMap<>();
        jdbc.queryForList("SELECT frame_no,location FROM engineering_screen_frame "
                        + "WHERE del_flag='0' AND v2_registered=1 AND frame_no IN (" + marks + ")", frameNos.toArray())
                .forEach(row -> result.put(String.valueOf(row.get("frame_no")),
                        row.get("location") == null ? "" : String.valueOf(row.get("location"))));
        return result;
    }
}
