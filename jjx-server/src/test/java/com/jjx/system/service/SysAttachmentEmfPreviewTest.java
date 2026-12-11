package com.jjx.system.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.mapper.SysOperLogMapper;
import com.jjx.system.service.impl.SysAttachmentServiceImpl;
import com.jjx.system.util.EmfPreviewRenderer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * dev-20261210-007：刀模 EMF 原图上传时，后端同一次请求派生 PNG 预览并与原图成对（drawing_no/file_role）。
 * 只验证附件写入行为，不连生产库、不启服务。
 */
@ExtendWith(MockitoExtension.class)
class SysAttachmentEmfPreviewTest {
    @Mock SysAttachmentMapper attachmentMapper;
    @Mock SysAttachmentRefMapper attachmentRefMapper;
    @Mock ProductMapper productMapper;
    @Mock JdbcTemplate jdbcTemplate;
    @Mock SysOperLogMapper sysOperLogMapper;
    @Mock AttachmentAccessService attachmentAccess;
    @Mock AttachmentSourcePolicy attachmentSources;
    @Mock AttachmentRefService attachmentRefs;
    @Mock ProductCustomerDocumentService customerDocuments;
    @TempDir Path uploadRoot;

    private SysAttachmentServiceImpl service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setup() {
        service = new SysAttachmentServiceImpl(attachmentMapper, attachmentRefMapper, productMapper,
                jdbcTemplate, sysOperLogMapper, objectMapper, attachmentAccess, attachmentSources,
                attachmentRefs, customerDocuments);
        ReflectionTestUtils.setField(service, "baseMapper", attachmentMapper);
        ReflectionTestUtils.setField(service, "uploadBasePath", uploadRoot.toString());
        var previews = new DieDrawingPreviewService(attachmentMapper, jdbcTemplate);
        ReflectionTestUtils.setField(previews, "uploadBasePath", uploadRoot.toString());
        ReflectionTestUtils.setField(service, "dieDrawingPreviews", previews);
    }

    @Test
    void dieEmfUploadCreatesPairedPngPreview() throws Exception {
        byte[] emf = sampleEmf();
        when(attachmentSources.check("engineering_die", 5L, true)).thenReturn("DM-000005");
        var file = new MockMultipartFile("file", "DM-TEST_第1行_刀模详情_原图.emf", "image/emf", emf);

        service.uploadAttachment(file, "engineering_die", 5L, null, "DIE_DRAWING", null);

        var captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(attachmentMapper, times(2)).insert(captor.capture());
        List<SysAttachment> saved = captor.getAllValues();
        SysAttachment original = saved.get(0), preview = saved.get(1);
        assertEquals("ORIGINAL", original.getFileRole());
        assertNotNull(original.getDrawingNo());
        assertTrue(original.getDrawingNo().startsWith("DIE-5-"), original.getDrawingNo());
        assertEquals("PRINT", preview.getFileRole());
        assertEquals(original.getDrawingNo(), preview.getDrawingNo());
        assertEquals("image/png", preview.getFileType());
        assertEquals("DM-TEST_第1行_刀模详情_原图_预览.png", preview.getFileName());
        assertEquals("engineering_die", preview.getBizType());
        assertEquals(5L, preview.getBizId());
        assertEquals("DIE_DRAWING", preview.getCategory());
        assertNotNull(preview.getSha256());

        Path png = uploadRoot.resolve(preview.getFilePath());
        assertTrue(Files.exists(png), "预览文件应落盘: " + png);
        byte[] bytes = Files.readAllBytes(png);
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals('P', bytes[1]);
        assertEquals('N', bytes[2]);
        assertEquals('G', bytes[3]);
        assertEquals((long) bytes.length, preview.getFileSize());
        var image = ImageIO.read(png.toFile());
        assertNotNull(image);
        assertEquals(EmfPreviewRenderer.PREVIEW_WIDTH, image.getWidth());
        assertEquals(EmfPreviewRenderer.PREVIEW_HEIGHT, image.getHeight());
        assertTrue(hasDarkPixel(image), "预览线条应为深色，不能因抗锯齿整体发灰");
    }

    @Test
    void brokenEmfKeepsOriginalAndDoesNotBlockUpload() throws Exception {
        when(attachmentSources.check("engineering_die", 5L, true)).thenReturn("DM-000005");
        var file = new MockMultipartFile("file", "坏文件.emf", "image/emf",
                "not-an-emf".getBytes(StandardCharsets.UTF_8));

        assertDoesNotThrow(() -> service.uploadAttachment(file, "engineering_die", 5L, null, "DIE_DRAWING", null));

        var captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(attachmentMapper, times(1)).insert(captor.capture());
        assertEquals("ORIGINAL", captor.getValue().getFileRole());
        assertNotNull(captor.getValue().getDrawingNo());
    }

    @Test
    void emfOutsideDieDrawingsIsNotPaired() throws Exception {
        when(attachmentSources.check("product", 9L, true)).thenReturn("P009");
        var file = new MockMultipartFile("file", "图纸.emf", "image/emf", sampleEmf());

        service.uploadAttachment(file, "product", 9L, null, null, null);

        var captor = ArgumentCaptor.forClass(SysAttachment.class);
        verify(attachmentMapper, times(1)).insert(captor.capture());
        assertNull(captor.getValue().getFileRole());
        assertNull(captor.getValue().getDrawingNo());
    }

    private static boolean hasDarkPixel(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int luminance = (((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF)) / 3;
                if (luminance < 128) return true;
            }
        }
        return false;
    }

    private byte[] sampleEmf() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/emf/die-sample.emf")) {
            assertNotNull(in, "缺少测试样本 /emf/die-sample.emf");
            return in.readAllBytes();
        }
    }
}
