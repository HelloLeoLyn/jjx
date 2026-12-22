package com.jjx.engineering.printing.film;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 印刷三对象模型命令（任务码 dev-20261202-003）。校验集中在 FilmService，record 只承载入参。 */
public final class FilmCommands {
    private FilmCommands() {}

    public record Activate(Integer expectedRevision,String reason) {}

    /** 作废色版行（任务码 dev-20261208-122）：终态不可逆，原因与操作人写入维护履历。 */
    public record VoidStyle(Integer expectedRevision,String reason) {}

    /** 手工共版（任务码 dev-20261222-010）：targetStyleId 为空表示解除本行共版；单条色版行一个共版组。 */
    public record CoPlate(Long targetStyleId) {}

    /** 新建样式：给了 styleId 复用已有，否则按字段新建（编号由后端生成）。 */
    public record StyleInput(Long styleId, String name, String colorNo, String inkNo,
                             String printSide, String finish, Integer mesh,
                             Long imageFileId, Long productId, List<Long> filmIds,
                             String status, Integer expectedRevision, Boolean clearImage, Long inkMaterialId, String printOptions) {
        public StyleInput(Long styleId, String name, String colorNo, String inkNo,
                             String printSide, String finish, Integer mesh,
                             Long imageFileId, Long productId, List<Long> filmIds,
                             String status, Integer expectedRevision, Boolean clearImage, Long inkMaterialId) {
            this(styleId, name, colorNo, inkNo, printSide, finish, mesh, imageFileId, productId, filmIds, status, expectedRevision, clearImage, inkMaterialId, null);
        }
    }

    /** 新建档案：叶子给 styles；组合给 childFilmIds。 */
    public record Create(String filmNo, String name, Long designFileId, List<StyleInput> styles,
                         List<Long> childFilmIds) {}

    /** 产品菲林聚合建单（dev-20261208-121）：一次提交建档案、主档、首版 V1 与色版行。 */
    public record ProductArchive(Long productId, String filmName, List<StyleRow> styles) {}

    /** 增补色版行（dev-20261208-135 / 137）：只往草稿里加一行，不发布。 */
    public record AppendStyle(Long productId, String name, String colorNo, String inkNo,
                              String printSide, String finish, Integer mesh,
                              Integer expectedRevision, Long expectedVersionId, String printOptions) {
        public AppendStyle(Long productId, String name, String colorNo, String inkNo,
                              String printSide, String finish, Integer mesh,
                              Integer expectedRevision, Long expectedVersionId) {
            this(productId, name, colorNo, inkNo, printSide, finish, mesh, expectedRevision, expectedVersionId, null);
        }
    }

    /** 草稿全量保存（dev-20261208-137）：表头与色版行一次写入 DRAFT，版本号不变。 */
    public record DraftSave(String filmName, Long designFileId, List<DraftStyle> styles, Integer expectedRevision) {}

    /**
     * styles 中 styleId 为空表示新增行；少于现有草稿行即视为作废。
     * 共版（dev-20261222-022）：coPlateStyleId=目标已有色版；coPlateRowIndex=本次提交 styles 内的行下标；
     * 两者只能给一个，保存时由服务端在建出色版行后写入共版组。
     */
    public record DraftStyle(Long styleId, String name, String colorNo, String inkNo,
                             String printSide, String finish, Integer mesh, String printOptions,
                             Long coPlateStyleId, Integer coPlateRowIndex) {
        public DraftStyle(Long styleId, String name, String colorNo, String inkNo,
                             String printSide, String finish, Integer mesh) {
            this(styleId, name, colorNo, inkNo, printSide, finish, mesh, null, null, null);
        }
        public DraftStyle(Long styleId, String name, String colorNo, String inkNo,
                             String printSide, String finish, Integer mesh, String printOptions) {
            this(styleId, name, colorNo, inkNo, printSide, finish, mesh, printOptions, null, null);
        }
    }

    public record DraftPublish(Integer expectedRevision) {}

    /** styleId 为空=新建色版行；非空=复用本产品已有色版行，跨产品一律拒绝。共版字段同 DraftStyle。 */
    public record StyleRow(Long styleId, String name, String colorNo, String inkNo,
                           String printSide, String finish, Integer mesh, String printOptions,
                           Long coPlateStyleId, Integer coPlateRowIndex) {
        public StyleRow(Long styleId, String name, String colorNo, String inkNo,
                           String printSide, String finish, Integer mesh) {
            this(styleId, name, colorNo, inkNo, printSide, finish, mesh, null, null, null);
        }
        public StyleRow(Long styleId, String name, String colorNo, String inkNo,
                           String printSide, String finish, Integer mesh, String printOptions) {
            this(styleId, name, colorNo, inkNo, printSide, finish, mesh, printOptions, null, null);
        }
    }

    /** 编辑档案：只允许改名称、设计图与样式关联（组合成员固定，只能通过拆片变化）。 */
    public record Update(String name, Long designFileId, List<StyleInput> styles, int expectedRevision) {}

    /** 档案启停：target 只接受 ACTIVE / DISABLED，原因可空但会留痕（dev-20261205-003）。 */
    public record StatusChange(String target, Integer expectedRevision, String reason) {}

    /**
     * 出片申请（dev-20261208-165 起多产品多行，dev-20261209-013 起提交只生成「待出片」）：
     * 每行按自己的生效版本冻结，返回 biz_request(PRINT_FILM) 申请单与逐张片身份。
     */
    public record MultiIssueProduct(Long productId, List<Long> styleIds) {}

    public record MultiIssue(List<MultiIssueProduct> products, BigDecimal quantity, String unit,
                             LocalDate dueDate, String remark, String operationId) {}

    /** 出片登记（dev-20261209-013）：纯登记动作，不驱动外部系统；待出片 → 待回片。 */
    public record CopyIssue(Integer expectedRevision, String operationId) {}

    /**
     * 单张回片登记（dev-20261209-013 / dev-20261216-031）：位置改为标准库位 locationId + 小格号 slotNo
     * （1-99，可空）；旧 location 文本保留为历史不再接收/写入。
     */
    public record CopyReceipt(String copyNo, Long locationId, Integer slotNo, String size, String material,
                              BigDecimal thicknessMm, Integer expectedRevision, String operationId) {}

    /** 出片申请：biz_request(PRINT_FILM)。 */
    public record Issue(BigDecimal quantity, String unit, LocalDate dueDate, String remark,String operationId) {
        public Issue(BigDecimal quantity,String unit,LocalDate dueDate,String remark){this(quantity,unit,dueDate,remark,null);}
    }

    /** 按菲林版本出片：版本身份与所选样式同事务冻结，实体片来源记录版本（任务码 dev-20261207-005）。 */
    public record IssueVersion(BigDecimal quantity, String unit, LocalDate dueDate, String remark,
                               List<Long> styleIds, String operationId, Boolean force, String forceReason) {
        public IssueVersion(BigDecimal quantity, String unit, LocalDate dueDate, String remark,
                            List<Long> styleIds, String operationId) {
            this(quantity, unit, dueDate, remark, styleIds, operationId, null, null);
        }

        public IssueVersion(BigDecimal quantity, LocalDate dueDate, List<Long> styleIds) {
            this(quantity, "张", dueDate, null, styleIds, null, null, null);
        }
    }

    /** 回片登记：更新申请时已建档的原片号，保持申请时冻结的样式覆盖。 */
    public record CopyInput(String copyNo, String location, String size, String material, BigDecimal thicknessMm,Long copyId,Integer expectedRevision) {
        public CopyInput(String no,String location,String size,String material,BigDecimal thickness){this(no,location,size,material,thickness,null,null);}
    }

    public record Receive(Long requestId, List<CopyInput> copies,String operationId) {
        public Receive(Long id,List<CopyInput> copies){this(id,copies,null);}
    }

    /**
     * 实物拆片子片（dev-20261209-002）：一组覆盖色版 + 可选子片图。
     * designFileId 为已上传附件（老入口沿用）；designImage 为在线裁剪/本地上传的 data URL，
     * 拆分时由后端挂到子片自己的 film_copy.design_file_id；两者都空表示「未裁剪/无图」。
     */
    public record SplitChild(String name, Long designFileId, String designSource, String designImage,
                             List<Long> styleIds) {
        /** 兼容老调用方（不含内嵌图片）。 */
        public SplitChild(String name, Long designFileId, String designSource, List<Long> styleIds) {
            this(name, designFileId, designSource, null, styleIds);
        }
    }

    public record Split(List<SplitChild> children,Integer expectedRevision,String operationId) {
        public Split(List<SplitChild> children){this(children,null,null);}
    }
    public record CopyAction(String action,Integer expectedRevision,String reason,String operationId) {}

    /** 实物资料维护：身份、来源、状态及内容快照不接受客户端改写。 */
    public record CopyMetadata(String location, String size, String material, BigDecimal thicknessMm,
                               Integer expectedRevision, String reason, String operationId) {}

    /**
     * 子片图更换（dev-20261209-003）：附件先经 /system/attachment/upload 上传（bizType=film_copy），
     * 这里只按附件ID绑定；换图新增附件、旧图保留，并记维护履历。
     */
    public record CopyDesign(Long attachmentId, String designSource, Integer expectedRevision, String reason) {}

}
