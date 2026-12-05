package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 档案原子建档、删除与启停的规则（dev-20261205-003）。 */
class FilmArchiveServiceTest {
    final FilmService films = mock(FilmService.class);
    final FilmArchiveRepository repository = mock(FilmArchiveRepository.class);
    final ISysAttachmentService attachments = mock(ISysAttachmentService.class);
    final FilmArchiveService service = new FilmArchiveService(films, repository, attachments);
    final FilmArchiveRepository.Film film = new FilmArchiveRepository.Film(5, "PF-2612-002", "ACTIVE", 3, null);
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setup() {
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("film-test");
    }

    @AfterEach
    void close() {
        security.close();
    }

    @Test
    void createUploadsDesignAndStyleImagesInsideOneCall() {
        MultipartFile design = new MockMultipartFile("design", "design.png", "image/png", new byte[]{1});
        MultipartFile image = new MockMultipartFile("images", "style.png", "image/png", new byte[]{2});
        when(films.create(any())).thenReturn(Map.of("filmId", 5L, "styleIds", List.of(6L, 7L)));
        when(attachments.uploadAttachment(eq(design), eq("print_film"), eq(5L), isNull())).thenReturn(90L);
        when(attachments.uploadAttachment(eq(image), eq("film-style"), eq(7L), isNull())).thenReturn(91L);

        Map<String, Object> created = service.createWithFiles(createCommand(), design, List.of(image), List.of(1));

        var order = inOrder(films, attachments, repository);
        order.verify(films).create(any());
        order.verify(attachments).uploadAttachment(eq(design), eq("print_film"), eq(5L), isNull());
        order.verify(repository).bindDesign(5L, 90L);
        order.verify(attachments).uploadAttachment(eq(image), eq("film-style"), eq(7L), isNull());
        order.verify(repository).bindStyleImage(7L, 91L);
        assertEquals(90L, created.get("designFileId"));
        assertEquals(List.of(91L), created.get("imageFileIds"));
    }

    @Test
    void imageSlotOutsideStyleRowsIsRejectedBeforeBinding() {
        MultipartFile image = new MockMultipartFile("images", "style.png", "image/png", new byte[]{2});
        when(films.create(any())).thenReturn(Map.of("filmId", 5L, "styleIds", List.of(6L)));

        assertThrows(BusinessException.class, () -> service.createWithFiles(createCommand(), null, List.of(image), List.of(3)));
        verify(attachments, never()).uploadAttachment(any(), anyString(), anyLong(), any());
        verify(repository, never()).bindStyleImage(anyLong(), anyLong());
    }

    @Test
    void referencedArchiveIsRejectedWithoutTouchingAttachmentsOrRow() {
        when(repository.lock(5)).thenReturn(film);
        when(repository.references(5)).thenReturn(Map.of("菲林片", 1, "出片申请", 1));

        BusinessException error = assertThrows(BusinessException.class, () -> service.delete(5, 3, "误建"));
        assertTrue(error.getMessage().contains("菲林片(1)"));
        assertTrue(error.getMessage().contains("请改用停用"));
        verify(attachments, never()).deleteAttachmentsByBiz(anyString(), anyLong());
        verify(repository, never()).delete(any());
    }

    @Test
    void unreferencedArchiveDeletesAttachmentsFirstThenRowsAndAudit() {
        when(repository.lock(5)).thenReturn(film);
        when(repository.references(5)).thenReturn(Map.of());
        when(repository.delete(film)).thenReturn(1);

        service.delete(5, 3, "误建");

        var order = inOrder(repository, attachments);
        order.verify(repository).lock(5);
        order.verify(repository).references(5);
        order.verify(attachments).deleteAttachmentsByBiz("print_film", 5L);
        order.verify(repository).deleteRelations(5);
        order.verify(repository).delete(film);
        order.verify(repository).recordDeletion(film, "film-test", "误建");
    }

    @Test
    void compositeMemberIsRejectedEvenWithoutOwnReferences() {
        when(repository.lock(5)).thenReturn(new FilmArchiveRepository.Film(5, "PF-2612-002", "ACTIVE", 3, 9L));
        BusinessException error = assertThrows(BusinessException.class, () -> service.delete(5, 3, ""));
        assertTrue(error.getMessage().contains("组合成员"));
        verify(attachments, never()).deleteAttachmentsByBiz(anyString(), anyLong());
        verify(repository, never()).delete(any());
    }

    @Test
    void changedRevisionOrConcurrentDeleteIsRejected() {
        when(repository.lock(5)).thenReturn(film);
        assertThrows(BusinessException.class, () -> service.delete(5, 2, ""));
        when(repository.references(5)).thenReturn(Map.of());
        when(repository.delete(film)).thenReturn(0);
        assertThrows(BusinessException.class, () -> service.delete(5, 3, ""));
        verify(repository, never()).recordDeletion(any(), anyString(), any());
    }

    @Test
    void sameStatusIsRejectedAndSwitchIsAudited() {
        when(repository.lock(5)).thenReturn(film);
        assertThrows(BusinessException.class,
                () -> service.changeStatus(5, new FilmCommands.StatusChange("ACTIVE", 3, null)));
        when(repository.updateStatus(film, "DISABLED", "film-test")).thenReturn(1);

        Map<String, Object> result = service.changeStatus(5, new FilmCommands.StatusChange("disabled", 3, "做错了"));

        assertEquals("DISABLED", result.get("status"));
        assertEquals(4, result.get("revision"));
        verify(repository).recordStatus(film, "DISABLED", "film-test", "做错了");
        verify(repository, never()).delete(any());
        verify(attachments, never()).deleteAttachmentsByBiz(anyString(), anyLong());
    }

    @Test
    void unknownTargetOrMissingRevisionIsRejectedBeforeLocking() {
        assertThrows(BusinessException.class,
                () -> service.changeStatus(5, new FilmCommands.StatusChange("EXHAUSTED", 3, null)));
        assertThrows(BusinessException.class,
                () -> service.changeStatus(5, new FilmCommands.StatusChange("DISABLED", null, null)));
        verify(repository, never()).updateStatus(any(), anyString(), anyString());
    }

    private FilmCommands.Create createCommand() {
        FilmCommands.StyleInput style = new FilmCommands.StyleInput(null, "反印", "RED", null, null, null,
                null, null, 1L, null, null, 0, null, null);
        return new FilmCommands.Create(null, "测试档案", null, List.of(style), null);
    }
}
