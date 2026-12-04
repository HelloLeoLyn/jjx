package com.jjx.system.domain.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 公共附件类型树：parent_id 为空即一级分类，非空即二级类型。
 * 历史附件引用的是 type_code（原字典 item_key），改名不做级联。
 */
@Data
@TableName("sys_attachment_type")
public class SysAttachmentType {
    @TableId(type = IdType.AUTO)
    private Long typeId;

    /** 上级分类；null = 一级分类 */
    private Long parentId;

    private String typeCode;

    private String typeName;

    private Integer sortOrder;

    private Integer isActive;

    /** 1 = 不在上传类型下拉中展示（工程图集/BOM 这类内部类型） */
    private Integer hidden;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    private Long tenantId;
}
