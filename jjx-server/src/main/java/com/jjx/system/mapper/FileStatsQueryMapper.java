package com.jjx.system.mapper;

import com.jjx.system.enums.AttachmentUploadState;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/** 文件统计读模型，沿用现有逻辑删除和上传状态过滤。 */
@Mapper
public interface FileStatsQueryMapper {
    @Select("""
            SELECT COALESCE(SUM(file_size), 0)
            FROM sys_attachment
            WHERE deleted = 0 AND create_time >= #{start}
              AND upload_state != #{excludedState}
            """)
    long addedSize(@Param("start") LocalDateTime start,
                   @Param("excludedState") AttachmentUploadState excludedState);
}
