package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 已有菲林规范增补色版行（任务码 dev-20261208-135）：一个事务内新建色版行 + 图案，
 * 以当前已发布版本的 content_snapshot 为底追加该行生成新版本并发布。
 * 只增不删：未变的行沿用原有行级生效指针，已作废/已停用行的状态与指针都不改；
 * 重复提交由「主档 revision + 当前已发布版本」双守卫拦下并给出明确 409。
 */
@Service
@RequiredArgsConstructor
public class FilmStyleAppendService {
    static final String BIZ_STYLE_IMAGE = "film-style";

    private final FilmProductArchiveRepository archiveRepository;
    private final FilmVersionRepository versionRepository;
    private final FilmVersionQuery versionQuery;
    private final FilmVersionSnapshot snapshots;
    private final ISysAttachmentService attachments;
    private final RedisSequenceService numbers;

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> append(FilmCommands.AppendStyle command, MultipartFile image) {
        String user = requireUser();
        check(command != null, "缺少色版行信息");
        long productId = command.productId() == null ? 0 : command.productId();
        check(productId > 0, "请选择产品");
        check(image != null && !image.isEmpty(), "请上传色版图案");
        String name = required(command.name(), 200, "色版名称");
        String colorNo = required(command.colorNo(), 100, "色号");
        String inkNo = optional(command.inkNo(), 200, "油墨");
        String printSide = optional(command.printSide(), 10, "印法");
        String finish = optional(command.finish(), 100, "表面效果");
        check(command.mesh() == null || command.mesh() > 0, "目数必须大于 0");
        if (archiveRepository.product(productId) == null) throw new BusinessException(404, "产品不存在");

        // 先锁主档：同一产品的取号、发布与增补串行；重复提交在锁内由版本守卫拒绝。
        FilmVersionModels.Master master = versionRepository.master(productId, true);
        if (master == null) throw new BusinessException(409, "该产品还没有菲林规范，请先新建菲林");
        FilmVersionModels.Version current = versionRepository.current(master.masterId());
        if (current == null) throw new BusinessException(409, "该产品还没有已发布菲林版本，请先发布版本");
        if (command.expectedVersionId() == null || command.expectedVersionId() != current.versionId())
            throw new BusinessException(409, "当前已发布版本已变化（可能已提交过），请刷新后重试");
        if (command.expectedRevision() == null || command.expectedRevision() != master.revision())
            throw new BusinessException(409, "菲林主档已变化，请刷新后重试");

        String styleNo = numbers.generateBusinessNumberByType("PRINT_STYLE", "ST-", "yyMM'-'", 4);
        long styleId = archiveRepository.createStyle(productId, styleNo, name, colorNo, inkNo,
                printSide, finish, command.mesh(), user);
        long imageFileId = attachments.uploadAttachment(image, BIZ_STYLE_IMAGE, styleId, null);
        archiveRepository.bindStyleImage(styleId, imageFileId, user);
        Map<String, Object> row = versionQuery.styles(List.of(styleId)).getFirst();
        check(row != null, "色版行创建失败");

        // 新版本内容 = 当前已发布内容原样复制 + 新行；不改既有行，也不改快照结构。
        ObjectNode previousContent = snapshots.parse(current.contentSnapshot());
        ObjectNode content = snapshots.appendStyle(previousContent, row);
        int versionNo = versionRepository.nextNumber(master.masterId());
        long versionId = versionRepository.insert(master.masterId(), versionNo, content.toString(), user);
        FilmVersionModels.Version draft = versionRepository.version(versionId);
        check(draft != null, "菲林版本创建失败");

        // 行级指针：已有行沿用当前指针（未变不换版），只有新行指向新版本。
        Map<Long, Long> pointers = versionRepository.stylePointers(master.masterId());
        Map<Long, Long> targets = new LinkedHashMap<>();
        for (Long existingStyleId : snapshots.stylesById(previousContent).keySet())
            targets.put(existingStyleId, pointers.getOrDefault(existingStyleId, current.versionId()));
        targets.put(styleId, versionId);

        versionRepository.publish(draft, user);
        versionRepository.pointStyles(master.masterId(), targets, user);
        linkFilm(previousContent, styleId, user);
        versionRepository.touched(master, user);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("productId", productId);
        result.put("masterId", master.masterId());
        result.put("previousVersionId", current.versionId());
        result.put("versionId", versionId);
        result.put("versionNo", versionNo);
        result.put("status", FilmVersionModels.Status.PUBLISHED.name());
        result.put("styleId", styleId);
        result.put("styleNo", styleNo);
        result.put("imageFileId", imageFileId);
        return result;
    }

    /** 新行挂到当前版本的设计来源档案，后续按档案选样式仍可用；旧版本没有来源档案时跳过。 */
    private void linkFilm(ObjectNode previousContent, long styleId, String user) {
        long filmId = previousContent.path("sourceFilm").path("filmId").asLong();
        if (filmId > 0) archiveRepository.link(filmId, styleId, user);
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
