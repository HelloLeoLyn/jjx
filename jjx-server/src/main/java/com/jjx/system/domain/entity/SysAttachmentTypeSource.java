package com.jjx.system.domain.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/** 二级类型 → 可用来源（多对多）；source_code 取自 AttachmentSourcePolicy 白名单。 */
@Data
@TableName("sys_attachment_type_source")
public class SysAttachmentTypeSource {
    @TableId(type = IdType.AUTO)
    private Long id;

    private Long typeId;

    private String sourceCode;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
