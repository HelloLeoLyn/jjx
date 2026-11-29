package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.annotation.JsonAnySetter;

/** 来源身份和图纸选择必须明确，目标内容继续使用原草稿命令。 */
public record ArtworkDerivationCommand(ArtworkCommands draft, Integer sourceRevision, String drawingMode) {
    @JsonAnySetter public void unknown(String field,Object value) { throw new IllegalArgumentException("未知字段 "+field); }
    void validate() {
        ArtworkCommands.check(draft!=null,"需要目标草稿内容");
        draft.validate();
        ArtworkCommands.check(sourceRevision!=null && sourceRevision>=0,"需要来源版本修订号");
        ArtworkCommands.check("REUSE".equals(drawingMode) || "REPLACE".equals(drawingMode),"请选择沿用或替换图纸");
        ArtworkCommands.required(draft.reason(),500,"修订或复制原因");
    }
}
