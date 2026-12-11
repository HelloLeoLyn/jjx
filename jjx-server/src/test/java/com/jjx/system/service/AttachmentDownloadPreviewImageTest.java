package com.jjx.system.service;

import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.enums.AttachmentUploadState;
import com.jjx.system.mapper.SysAttachmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 附件缩略图接口：EMF 现场转 PNG、位图原样返回、其它类型 404（dev-20261211-028）。 */
class AttachmentDownloadPreviewImageTest {

    private SysAttachmentMapper files;
    private AttachmentAccessService access;
    private AttachmentDownloadService service;

    @TempDir
    Path uploadRoot;

    @BeforeEach
    void setUp() {
        files = mock(SysAttachmentMapper.class);
        access = mock(AttachmentAccessService.class);
        service = new AttachmentDownloadService(files, access, mock(AttachmentRefService.class));
        ReflectionTestUtils.setField(service, "uploadBasePath", uploadRoot.toString());
    }

    @Test
    void emfIsRenderedToPng() throws Exception {
        Path target = uploadRoot.resolve("engineering_die/temp.emf");
        Files.createDirectories(target.getParent());
        try (InputStream in = getClass().getResourceAsStream("/emf/die-sample.emf")) {
            assertNotNull(in, "缺少测试样本 /emf/die-sample.emf");
            Files.copy(in, target);
        }
        when(files.selectById(1L)).thenReturn(file(1L, "刀模图.emf", "image/emf",
                "engineering_die/temp.emf", "DIE_DRAWING"));

        ResponseEntity<Resource> response = service.previewImage(1L);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
        byte[] bytes = response.getBody().getInputStream().readAllBytes();
        assertEquals((byte) 0x89, bytes[0]);
        assertEquals('P', bytes[1]);
        assertEquals('N', bytes[2]);
        assertEquals('G', bytes[3]);
        verify(access).checkRead(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void bitmapIsReturnedAsIs() throws Exception {
        Path target = uploadRoot.resolve("engineering_die/temp.png");
        Files.createDirectories(target.getParent());
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        Files.write(target, png);
        when(files.selectById(2L)).thenReturn(file(2L, "预览.png", "image/png",
                "engineering_die/temp.png", "DIE_DRAWING"));

        ResponseEntity<Resource> response = service.previewImage(2L);

        assertEquals(200, response.getStatusCode().value());
        assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
        assertArrayEquals(png, response.getBody().getInputStream().readAllBytes());
    }

    @Test
    void unsupportedTypeReturnsEmptyBody() {
        when(files.selectById(3L)).thenReturn(file(3L, "图纸.pdf", "application/pdf",
                "engineering_die/temp.pdf", "DIE_DRAWING"));

        ResponseEntity<Resource> response = service.previewImage(3L);

        assertEquals(200, response.getStatusCode().value());
        assertNull(response.getBody());
    }

    private SysAttachment file(Long id, String name, String mime, String path, String category) {
        SysAttachment file = new SysAttachment();
        file.setId(id);
        file.setFileName(name);
        file.setFileType(mime);
        file.setFilePath(path);
        file.setCategory(category);
        file.setUploadState(AttachmentUploadState.BOUND);
        file.setDeleted(false);
        return file;
    }
}
