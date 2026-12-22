package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 路线未保存行图片：临时草稿图片绑定到同事务创建的色版草稿，校验归属、类型与重复绑定。 */
class FilmRouteDraftImageTest {
    private final Map<String, Object> styleRow = new LinkedHashMap<>();
    private final Map<String, Object> fileRow = new LinkedHashMap<>();
    private final Map<String, Object> refRow = new LinkedHashMap<>();
    private final List<Update> updates = new ArrayList<>();
    private JdbcTemplate jdbc;
    private FilmService service;
    private MockedStatic<SecurityUtils> security;

    record Update(String sql, Object[] args) {}

    class FakeJdbc extends JdbcTemplate {
        @Override
        public List<Map<String, Object>> queryForList(String sql, Object... args) {
            if (sql.startsWith("SELECT style_id,style_no,product_id,status,image_file_id"))
                return List.of(styleRow);
            if (sql.startsWith("SELECT id,upload_state,upload_owner,file_type,deleted,biz_type,biz_id"))
                return List.of(fileRow);
            if (sql.startsWith("SELECT id,source_type,create_by,draft_key,product_id"))
                return List.of(refRow);
            throw new AssertionError("unexpected query: " + sql);
        }

        @Override
        public int update(String sql, Object... args) {
            updates.add(new Update(sql, args));
            return 1;
        }
    }

    @BeforeEach
    void setup() {
        styleRow.clear();
        styleRow.put("style_id", 21L);
        styleRow.put("style_no", "ST21");
        styleRow.put("product_id", 7L);
        styleRow.put("status", "DRAFT");
        styleRow.put("image_file_id", null);
        fileRow.clear();
        fileRow.put("id", 91L);
        fileRow.put("upload_state", "TEMP");
        fileRow.put("upload_owner", "77");
        fileRow.put("file_type", "image/png");
        fileRow.put("deleted", 0);
        fileRow.put("biz_type", null);
        fileRow.put("biz_id", null);
        refRow.clear();
        refRow.put("id", 5L);
        refRow.put("source_type", "film-style");
        refRow.put("create_by", "77");
        refRow.put("draft_key", "route-key-0001");
        refRow.put("product_id", 7L);
        updates.clear();
        jdbc = new FakeJdbc();
        FilmQuery query = mock(FilmQuery.class);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("styleId", 21L);
        detail.put("styleNo", "ST21");
        detail.put("imageFileId", 91L);
        detail.put("revision", 1);
        when(query.style(21L)).thenReturn(detail);
        when(query.filmIdsOfStyle(21L)).thenReturn(List.of());
        service = new FilmService(jdbc, mock(RedisSequenceService.class), query, mock(StyleDeletionRepository.class));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        security.when(SecurityUtils::getUserId).thenReturn(77L);
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
    }

    @Test
    void bindsOwnedImageDraftToStyleAndRemovesDraftRef() {
        Map<String, Object> result = service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001");
        assertEquals(91L, result.get("imageFileId"));
        assertEquals(3, updates.size());
        assertTrue(updates.get(0).sql().startsWith("UPDATE style SET image_file_id=?"));
        assertArrayEquals(new Object[] {91L, "tester", 21L}, updates.get(0).args());
        assertTrue(updates.get(1).sql().startsWith("UPDATE sys_attachment SET upload_state='BOUND'"));
        assertArrayEquals(new Object[] {21L, 91L}, updates.get(1).args());
        assertTrue(updates.get(2).sql().startsWith("UPDATE sys_attachment_ref SET deleted=1"));
        assertArrayEquals(new Object[] {"tester", "tester", 5L}, updates.get(2).args());
    }

    @Test
    void rejectsImageOwnedByAnotherUser() {
        fileRow.put("upload_owner", "88");
        var error = assertThrows(BusinessException.class,
                () -> service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001"));
        assertTrue(error.getMessage().contains("只能绑定本人上传的待保存图片"));
        assertTrue(updates.isEmpty());
    }

    @Test
    void rejectsNonImageDraftAttachment() {
        fileRow.put("file_type", "application/pdf");
        var error = assertThrows(BusinessException.class,
                () -> service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001"));
        assertTrue(error.getMessage().contains("仅支持图片作为色版样式图片"));
        assertTrue(updates.isEmpty());
    }

    @Test
    void rejectsImageAlreadyBoundToAnotherStyle() {
        fileRow.put("upload_state", "BOUND");
        fileRow.put("biz_type", "film-style");
        fileRow.put("biz_id", 99L);
        var error = assertThrows(BusinessException.class,
                () -> service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001"));
        assertTrue(error.getMessage().contains("已被其他业务使用"));
        assertTrue(updates.isEmpty());
    }

    @Test
    void rejectsDraftRefFromAnotherPrintRow() {
        refRow.put("draft_key", "route-key-other");
        var error = assertThrows(BusinessException.class,
                () -> service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001"));
        assertTrue(error.getMessage().contains("草稿记录不存在或不属于当前印刷行"));
        assertTrue(updates.isEmpty());
    }

    @Test
    void repeatedBindOfSameStyleImageIsIdempotent() {
        styleRow.put("image_file_id", 91L);
        fileRow.put("upload_state", "BOUND");
        fileRow.put("biz_type", "film-style");
        fileRow.put("biz_id", 21L);
        Map<String, Object> result = service.bindRouteDraftImage(21L, 91L, 7L, "route-key-0001");
        assertEquals(91L, result.get("imageFileId"));
        assertTrue(updates.isEmpty());
    }
}
