package com.jjx.system.service;

import com.jjx.system.domain.vo.FileStatsVO;
import com.jjx.system.mapper.FileStatsQueryMapper;
import com.jjx.system.mapper.SysAttachmentMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FileBackupStatsTest {
    @TempDir Path directory;

    @Test
    void excludesDefaultAndNestedCustomBackupAndSharesDateWindow() throws Exception {
        Path upload = Files.createDirectory(directory.resolve("upload"));
        Files.writeString(upload.resolve("business.txt"), "abc");
        Files.writeString(Files.createDirectories(upload.resolve("backup/deep")).resolve("old"), "backup");
        Path custom = Files.createDirectories(upload.resolve("archive/daily"));
        Files.writeString(custom.resolve("copy"), "custom backup");
        SysAttachmentMapper attachments = mock(SysAttachmentMapper.class);
        FileStatsQueryMapper query = mock(FileStatsQueryMapper.class);
        FileStatsVO.DailyStat today = new FileStatsVO.DailyStat();
        today.setCount(0L);
        today.setSize(0L);
        when(query.addedSummary(any(), any(), any())).thenReturn(today);
        when(query.dailyStats(any(), any(), any())).thenReturn(List.of());
        when(query.bizStats(any())).thenReturn(List.of());
        when(attachments.selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of());
        FileBackupService service = new FileBackupService(attachments, query,
                mock(SysConfigService.class, withSettings().mockMaker(org.mockito.MockMakers.SUBCLASS)), null, null, null);
        ReflectionTestUtils.setField(service, "uploadBasePath", upload.toString());
        ReflectionTestUtils.setField(service, "backupBasePath", upload.resolve("archive").toString());
        FileStatsVO stats = service.stats();
        assertEquals(1L, stats.getTotalCount());
        assertEquals(3L, stats.getTotalSize());
        var start = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        var end = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        verify(query).addedSummary(start.capture(), end.capture(), any());
        assertEquals(start.getValue().plusDays(1), end.getValue());
        verify(query).dailyStats(eq(start.getValue().minusDays(29)), eq(end.getValue()), any());
        ReflectionTestUtils.setField(service, "backupBasePath", directory.resolve("external").toString());
        assertEquals(2L, service.stats().getTotalCount());
    }
}
