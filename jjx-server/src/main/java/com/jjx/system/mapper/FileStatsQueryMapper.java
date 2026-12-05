package com.jjx.system.mapper;

import com.jjx.system.enums.AttachmentUploadState;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import com.jjx.system.domain.vo.FileStatsVO;

/** 文件统计读模型，沿用现有逻辑删除和上传状态过滤。 */
@Mapper
public interface FileStatsQueryMapper {
    @Select("""
            SELECT COUNT(*) AS count, COALESCE(SUM(file_size), 0) AS size
            FROM sys_attachment
            WHERE deleted = 0 AND create_time >= #{start} AND create_time < #{end} AND upload_state != #{excludedState}
            """)
    FileStatsVO.DailyStat addedSummary(@Param("start") LocalDateTime start,
                                     @Param("end") LocalDateTime end,
                                     @Param("excludedState") AttachmentUploadState excludedState);

    @Select("""
            SELECT DATE(create_time) AS date, COUNT(*) AS count, COALESCE(SUM(file_size), 0) AS size
            FROM sys_attachment
            WHERE deleted = 0 AND create_time >= #{start} AND create_time < #{end} AND upload_state != #{excludedState}
            GROUP BY DATE(create_time) ORDER BY DATE(create_time)
            """)
    List<FileStatsVO.DailyStat> dailyStats(@Param("start") LocalDateTime start,
                                         @Param("end") LocalDateTime end,
                                         @Param("excludedState") AttachmentUploadState excludedState);

    // 二进制分组保留 Java 字符串的大小写与尾部空格差异；空白分类仍由 Java 归并。
    @Select("""
            SELECT CAST(biz_type AS BINARY) AS biz_type, COUNT(*) AS count,
                   COALESCE(SUM(file_size), 0) AS size
            FROM sys_attachment
            WHERE deleted = 0 AND upload_state != #{excludedState}
            GROUP BY CAST(biz_type AS BINARY)
            """)
    List<FileStatsVO.BizTypeStat> bizStats(@Param("excludedState") AttachmentUploadState excludedState);

    @Select("""
            SELECT COALESCE(SUM(file_size), 0)
            FROM sys_attachment
            WHERE deleted = 0 AND create_time >= #{start} AND create_time < #{end}
              AND upload_state != #{excludedState}
            """)
    long addedSize(@Param("start") LocalDateTime start,
                   @Param("end") LocalDateTime end,
                   @Param("excludedState") AttachmentUploadState excludedState);
}
