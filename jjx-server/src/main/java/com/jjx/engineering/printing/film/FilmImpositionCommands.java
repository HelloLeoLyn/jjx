package com.jjx.engineering.printing.film;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 菲林拼版命令（任务码 dev-20261208-160）：拼版属实物层，行 = 产品色版行 + 来源版本 + 版面位置。
 * 校验集中在 FilmImpositionService，record 只承载入参。
 */
public final class FilmImpositionCommands {
    private FilmImpositionCommands() {}

    /** 拼版行入参：色版行与来源版本必填；位置可空（默认 0），旋转只接受 0/90/180/270。 */
    public record LineInput(Long styleId, Long filmVersionId, BigDecimal x, BigDecimal y,
                            Integer rotation, Integer sortNo) {}

    /** 新建/编辑拼版：lines 为全量行集合，编辑时整体替换（已出片的历史快照不受影响）。 */
    public record Save(String name, String remark, List<LineInput> lines, Integer expectedRevision) {}

    /** 拼版启停：target 只接受 ACTIVE / DISABLED，停用后不能再出片但历史片保留。 */
    public record Status(String target, Integer expectedRevision, String reason) {}

    /**
     * 绑定拼版图（dev-20261209-001）：文件先走通用附件上传（bizType=film_imposition、bizId=拼版ID），
     * 再按附件ID绑定；绑定即记录当前版式指纹。换图新增附件，不覆盖旧图。
     */
    public record Design(Long attachmentId, Integer expectedRevision, String reason) {}

    /** 按拼版出片：一次生成 quantity 张实体片，每张覆盖拼版全部行；force 仅用于确认重出。 */
    public record Issue(BigDecimal quantity, String unit, LocalDate dueDate, String remark,
                        String operationId, Boolean force, String forceReason) {
        public Issue(BigDecimal quantity, String unit, LocalDate dueDate, String remark,
                     String operationId) {
            this(quantity, unit, dueDate, remark, operationId, null, null);
        }

        public Issue(BigDecimal quantity, LocalDate dueDate) {
            this(quantity, "张", dueDate, null, null, null, null);
        }
    }
}
