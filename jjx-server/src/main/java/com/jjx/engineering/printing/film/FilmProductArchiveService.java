package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 新建菲林聚合建单（任务码 dev-20261208-121）：一次事务落「叶子档案 + 菲林主档 + 首版 V1(PUBLISHED)
 * + 色版行 + film_style_rel + 行级生效指针 + 设计图/图案附件」。
 * 一产品一张菲林规范：主档已存在或产品已有叶子档案时 409，绝不做覆盖；全流程失败整单回滚。
 */
@Service
@RequiredArgsConstructor
public class FilmProductArchiveService {
    static final String BIZ_DESIGN = "print_film";
    static final String BIZ_STYLE_IMAGE = "film-style";
    static final String STYLE_ACTIVE = "ACTIVE";

    private final FilmProductArchiveRepository repository;
    private final FilmVersionRepository versionRepository;
    private final FilmVersionService versionService;
    private final ISysAttachmentService attachments;
    private final RedisSequenceService numbers;
    /** 保存时待定共版（dev-20261222-022）；可选注入兼容既有手工构造测试。 */
    @Autowired(required = false)
    private FilmStyleCoPlateService coPlateService;
    @Autowired(required = false)
    private FilmStyleNumberService styleNumbers;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> create(FilmCommands.ProductArchive command, MultipartFile design,
                                      List<MultipartFile> images, List<Integer> imageSlots) {
        String user = requireUser();
        check(command != null, "缺少建档信息");
        long productId = command.productId() == null ? 0 : command.productId();
        check(productId > 0, "请选择产品");
        List<FilmCommands.StyleRow> rows = command.styles();
        check(rows != null && !rows.isEmpty() && rows.size() <= 100, "请录入1至100个色版行");
        Map<String, Object> product = repository.product(productId);
        if (product == null) throw new BusinessException(404, "产品不存在");
        check(design != null && !design.isEmpty(), "请上传完整设计图");

        Map<Integer, MultipartFile> rowImages = imageSlots(rows.size(), images, imageSlots);
        for (int index = 0; index < rows.size(); index += 1) {
            FilmCommands.StyleRow row = rows.get(index);
            check(row != null, "色版行不能为空");
            if (row.styleId() != null) {
                Map<String, Object> style = repository.style(row.styleId());
                check(style != null, "色版行不存在：" + row.styleId());
                if (!(style.get("productId") instanceof Number owner && owner.longValue() == productId))
                    throw new BusinessException(409, "色版行不属于当前产品：" + row.styleId());
                check(STYLE_ACTIVE.equals(Objects.toString(style.get("status"), null)), "请先启用全部色版行");
                check(style.get("imageFileId") instanceof Number, "色版行缺少图案：" + row.styleId());
                check(!rowImages.containsKey(index), "复用色版行不能重复上传图案：" + row.styleId());
            } else {
                required(row.name(), 200, "色版名称");
                required(row.colorNo(), 100, "色号");
                optional(row.inkNo(), 200, "油墨");
                optional(row.printSide(), 10, "印刷方式");
                FilmPrintOptions.normalize(row.printOptions());
                optional(row.finish(), 100, "色版备注");
                check(row.mesh() == null || row.mesh() > 0, "目数必须大于 0");
                check(rowImages.containsKey(index), "第 " + (index + 1) + " 个色版行没有上传图案");
            }
        }
        if (hasFilmArchive(productId))
            throw new BusinessException(409, "该产品已建立菲林规范，不能重复建档");

        String filmNo = numbers.generateBusinessNumberByType("PRINT_FILM", "FL-", "yyMM'-'", 4);
        String filmName = optionalText(command.filmName(), 200, "菲林名称");
        if (filmName == null) filmName = Objects.toString(product.get("productName"), null);
        long filmId = repository.createFilm(filmNo, filmName, user);
        try {
            versionRepository.createMasterStrict(productId, user);
        } catch (DuplicateKeyException error) {
            throw new BusinessException(409, "该产品已建立菲林规范，不能重复建档");
        }
        FilmVersionModels.Master master = versionRepository.master(productId, true);
        check(master != null, "菲林主档创建失败");

        List<Long> styleIds = new ArrayList<>();
        List<Long> createdStyleIds = new ArrayList<>();
        Map<Long, MultipartFile> pendingImages = new LinkedHashMap<>();
        for (int index = 0; index < rows.size(); index += 1) {
            FilmCommands.StyleRow row = rows.get(index);
            long styleId;
            if (row.styleId() != null) {
                styleId = row.styleId();
            } else {
                String styleNo = styleNumbers == null
                        ? numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4)
                        : styleNumbers.next(productId);
                styleId = repository.createStyle(productId, styleNo, required(row.name(), 200, "色版名称"),
                        required(row.colorNo(), 100, "色号"), optional(row.inkNo(), 200, "油墨"),
                        optional(row.printSide(), 10, "印法"), optional(row.finish(), 100, "色版备注"),
                        row.mesh(), user);
                repository.setPrintOptions(styleId, FilmPrintOptions.normalize(row.printOptions()));
                createdStyleIds.add(styleId);
                pendingImages.put(styleId, rowImages.get(index));
            }
            repository.link(filmId, styleId, user);
            styleIds.add(styleId);
        }
        applyPendingCoPlate(rows, styleIds);

        long designFileId = attachments.uploadAttachment(design, BIZ_DESIGN, filmId, null);
        repository.bindDesign(filmId, designFileId, user);
        List<Long> imageFileIds = new ArrayList<>();
        for (long styleId : createdStyleIds) {
            long fileId = attachments.uploadAttachment(pendingImages.get(styleId), BIZ_STYLE_IMAGE, styleId, null);
            repository.bindStyleImage(styleId, fileId, user);
            imageFileIds.add(fileId);
        }
        // 首版沿用 FilmVersionService 的建草稿+发布管线：build 内部用 requireFile 校验设计图与每行图案，
        // 发布时按行写 film_style_current，全部指针自然指向首版 V1；任一步失败整单回滚。
        FilmVersionModels.Version draft = versionService.create(productId,
                new FilmVersionModels.Draft(filmId, styleIds, master.revision()));
        FilmVersionModels.Version published = versionService.publish(productId, draft.versionId(),
                new FilmVersionModels.Revision(draft.revision()));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", productId);
        result.put("filmId", filmId);
        result.put("filmNo", filmNo);
        result.put("filmName", filmName);
        result.put("kind", "LEAF");
        result.put("masterId", master.masterId());
        result.put("versionId", published.versionId());
        result.put("versionNo", published.versionNo());
        result.put("status", published.status().name());
        result.put("styleIds", styleIds);
        result.put("designFileId", designFileId);
        result.put("imageFileIds", imageFileIds);
        return result;
    }

    /** 待定共版目标按提交行解析后写组；未配置共版服务时只在有目标时报错，避免静默丢关系。 */
    private void applyPendingCoPlate(List<FilmCommands.StyleRow> rows, List<Long> styleIds) {
        List<Long> targets = new ArrayList<>();
        boolean any = false;
        for (int index = 0; index < rows.size(); index += 1) {
            FilmCommands.StyleRow row = rows.get(index);
            Long target = FilmStyleCoPlateService.resolvePendingTarget(index, row.coPlateStyleId(),
                    row.coPlateRowIndex(), styleIds);
            if (target != null) any = true;
            targets.add(target);
        }
        if (!any) return;
        if (coPlateService == null) throw new BusinessException(500, "共版服务未就绪，请稍后重试");
        coPlateService.applyPending(styleIds, targets);
    }

    /** 主档或历史叶子档案任一存在即视为该产品已有规范；查询与插入同事务，唯一键兜底并发。 */
    private boolean hasFilmArchive(long productId) {
        if (repository.masterExists(productId)) return true;
        List<Long> styleIds = repository.styleIdsOfProduct(productId);
        if (styleIds.isEmpty()) return false;
        return repository.leafFilmCount(repository.filmIdsOfStyles(styleIds)) > 0;
    }

    /** images 与 imageSlots 一一对应；slot 是 command.styles 的行下标，重复或越界直接拒绝。 */
    private static Map<Integer, MultipartFile> imageSlots(int rowCount, List<MultipartFile> images,
                                                          List<Integer> slots) {
        List<MultipartFile> files = images == null ? List.of() : images;
        List<Integer> positions = slots == null ? List.of() : slots;
        check(files.size() == positions.size(), "色版图片与行号不匹配，请刷新后重试");
        Map<Integer, MultipartFile> result = new LinkedHashMap<>();
        for (int index = 0; index < files.size(); index += 1) {
            MultipartFile file = files.get(index);
            Integer slot = positions.get(index);
            check(file != null && !file.isEmpty(), "色版图片不能为空");
            check(slot != null && slot >= 0 && slot < rowCount, "色版图片与行号不匹配，请刷新后重试");
            check(result.put(slot, file) == null, "一个色版行只能上传一张图案");
        }
        return result;
    }

    private static String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private static String required(String value, int max, String label) {
        String text = optionalText(value, max, label);
        check(text != null, "请填写" + label);
        return text;
    }

    private static String optional(String value, int max, String label) {
        return optionalText(value, max, label);
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        check(text.length() <= max, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new BusinessException(422, message);
    }
}
