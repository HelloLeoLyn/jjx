package com.jjx.system.service;

import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.mapper.SysAttachmentMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 预上传绑定链路：TEMP 附件（落盘名 uuid.bin）在绑定 engineering_die 时补 role/drawing_no 并派生 PNG 预览
 * （dev-20261211-024）。用 H2 只承托 sys_attachment 的两条 SQL，渲染与落盘走真实文件。
 */
class DieDrawingPreviewBindingTest {

    private Connection db;
    private JdbcTemplate jdbc;
    private SysAttachmentMapper files;
    private DieDrawingPreviewService service;

    @TempDir
    Path uploadRoot;

    @BeforeEach
    void setUp() throws Exception {
        db = DriverManager.getConnection("jdbc:h2:mem:die_preview_bind;MODE=MySQL");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(db, true));
        jdbc.execute("CREATE TABLE sys_attachment(id BIGINT AUTO_INCREMENT PRIMARY KEY,biz_type VARCHAR(32),"
                + "biz_id BIGINT,file_name VARCHAR(255),file_path VARCHAR(255),file_size BIGINT,file_type VARCHAR(64),"
                + "category VARCHAR(64),version VARCHAR(64),drawing_no VARCHAR(80),drawing_name VARCHAR(128),"
                + "file_role VARCHAR(20),sha256 VARCHAR(64),image_width INT,image_height INT,"
                + "upload_state VARCHAR(20),deleted INT DEFAULT 0)");
        files = mock(SysAttachmentMapper.class);
        service = new DieDrawingPreviewService(files, jdbc);
        ReflectionTestUtils.setField(service, "uploadBasePath", uploadRoot.toString());
    }

    @AfterEach
    void tearDown() throws Exception {
        if (db != null) db.close();
    }

    @Test
    void bindsTempEmfAndCreatesPairedPreview() throws Exception {
        SysAttachment original = tempEmf("DM-000005_刀模图.emf");

        service.ensurePreview(original, 5L);

        assertEquals("ORIGINAL", original.getFileRole());
        assertEquals("DIE-5-abcdef012345", original.getDrawingNo());
        ArgumentCaptor<SysAttachment> captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(files).insert(captor.capture());
        SysAttachment preview = captor.getValue();
        assertEquals("PRINT", preview.getFileRole());
        assertEquals("DIE-5-abcdef012345", preview.getDrawingNo());
        assertEquals("image/png", preview.getFileType());
        assertEquals("DM-000005_刀模图_预览.png", preview.getFileName());
        assertEquals("engineering_die", preview.getBizType());
        assertEquals(5L, preview.getBizId());
        assertTrue(Files.exists(uploadRoot.resolve(preview.getFilePath())), preview.getFilePath());
    }

    @Test
    void nonEmfTempFileIsLeftAlone() throws Exception {
        SysAttachment original = tempEmf("刀模图.pdf");

        service.ensurePreview(original, 5L);

        assertNull(original.getFileRole());
        assertNull(original.getDrawingNo());
        verify(files, never()).insert(any(SysAttachment.class));
    }

    @Test
    void existingPreviewIsNotDuplicated() throws Exception {
        jdbc.update("INSERT INTO sys_attachment(drawing_no,file_role,deleted) VALUES (?,?,0)",
                "DIE-5-abcdef012345", "PRINT");
        SysAttachment original = tempEmf("DM-000005_刀模图.emf");

        service.ensurePreview(original, 5L);

        assertEquals("ORIGINAL", original.getFileRole());
        verify(files, never()).insert(any(SysAttachment.class));
    }

    @Test
    void brokenEmfDoesNotBreakBinding() throws Exception {
        Path rel = Path.of("attachment-temp", UUID.randomUUID() + ".bin");
        Path target = uploadRoot.resolve(rel);
        Files.createDirectories(target.getParent());
        Files.writeString(target, "not-an-emf");
        SysAttachment original = new SysAttachment();
        original.setId(7L);
        original.setFileName("坏文件.emf");
        original.setFilePath(rel.toString());
        original.setSha256("abcdef0123456789abcdef");
        original.setBizType("engineering_die");
        original.setBizId(5L);

        assertDoesNotThrow(() -> service.ensurePreview(original, 5L));

        assertEquals("ORIGINAL", original.getFileRole());
        verify(files, never()).insert(any(SysAttachment.class));
    }

    private SysAttachment tempEmf(String name) throws Exception {
        Path rel = Path.of("attachment-temp", UUID.randomUUID() + ".bin");
        Path target = uploadRoot.resolve(rel);
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getResourceAsStream("/emf/die-sample.emf")) {
            assertNotNull(in, "缺少测试样本 /emf/die-sample.emf");
            Files.copy(in, target);
        }
        SysAttachment file = new SysAttachment();
        file.setId(7L);
        file.setFileName(name);
        file.setFilePath(rel.toString());
        file.setSha256("abcdef0123456789abcdef");
        file.setBizType("engineering_die");
        file.setBizId(5L);
        file.setCategory("DIE_DRAWING");
        return file;
    }
}
