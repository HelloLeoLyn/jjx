package com.jjx.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.system.domain.entity.SysAttachmentType;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysAttachmentTypeMapper extends BaseMapper<SysAttachmentType> {

    /** 历史引用计数：附件引用表按 type_code 关联，删类型前必须为 0。 */
    @Select("SELECT COUNT(*) FROM sys_attachment_ref WHERE document_type=#{code} AND deleted=0")
    int countReferences(@Param("code") String code);
}
