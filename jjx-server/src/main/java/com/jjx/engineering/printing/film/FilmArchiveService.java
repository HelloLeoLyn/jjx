package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 菲林档案归档入口（任务码 dev-20261205-003）：一次请求完成「档案 + 样式 + 设计图 + 样式图片」，
 * 任何一步失败整单回滚，不再出现“档案已建、图片没传完，再点保存又建一张”。
 * 删除/启停与样式删除同口径：后端维护引用规则，前端只给入口。
 */
@Service
@RequiredArgsConstructor
public class FilmArchiveService {
    static final String STATUS_ACTIVE = "ACTIVE";
    static final String STATUS_DISABLED = "DISABLED";

    private final FilmService films;
    private final FilmArchiveRepository repository;
    private final ISysAttachmentService attachments;

    /** 建档与图片同一事务：先建档案/样式，再把文件挂到对应设计图/样式图片列。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> createWithFiles(FilmCommands.Create command, MultipartFile design,
                                               List<MultipartFile> images, List<Integer> imageSlots) {
        // 复制一份再补附件字段：创建结果可能是只读 Map，归档层不直接改别人的返回值。
        Map<String, Object> created = new LinkedHashMap<>(films.create(command));
        long filmId = ((Number) created.get("filmId")).longValue();
        List<Long> styleIds = orderedStyleIds(created);
        if (design != null && !design.isEmpty()) {
            long fileId = attachments.uploadAttachment(design, "print_film", filmId, null);
            repository.bindDesign(filmId, fileId);
            created.put("designFileId", fileId);
        }
        if (images != null && !images.isEmpty()) {
            List<Long> imageFileIds = new ArrayList<>();
            for (int index = 0; index < images.size(); index += 1) {
                MultipartFile image = images.get(index);
                if (image == null || image.isEmpty()) continue;
                int slot = imageSlots == null || index >= imageSlots.size() || imageSlots.get(index) == null
                        ? -1 : imageSlots.get(index);
                if (slot < 0 || slot >= styleIds.size())
                    throw new BusinessException(422, "样式图片与样式行不匹配，请刷新后重试");
                long styleId = styleIds.get(slot);
                long fileId = attachments.uploadAttachment(image, "film-style", styleId, null);
                repository.bindStyleImage(styleId, fileId);
                imageFileIds.add(fileId);
            }
            created.put("imageFileIds", imageFileIds);
        }
        return created;
    }

    /**
     * 删除档案：只允许完全无引用的档案；有引用退回 409 并提示改用停用，不做级联拆引用。
     * 引用核查与删除在同一事务内、档案行已 FOR UPDATE，避免核查后被并发绑定。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void delete(long filmId, int expectedRevision, String reason) {
        String user = requireUser();
        FilmArchiveRepository.Film film = repository.lock(filmId);
        check(film != null, 404, "档案不存在，请刷新列表");
        check(film.revision() == expectedRevision, 409, "档案已变化，请刷新后重试");
        check(film.parentFilmId() == null, 409, "档案是组合成员，不能单独删除；请先在组合中处理");
        Map<String, Integer> refs = repository.references(filmId);
        if (!refs.isEmpty()) {
            StringBuilder detail = new StringBuilder();
            refs.forEach((label, count) -> detail.append(detail.isEmpty() ? "" : "、").append(label).append("(").append(count).append(")"));
            throw new BusinessException(409, "档案已被引用，不能删除：" + detail + "；请改用停用");
        }
        String note = optionalText(reason, 300, "删除原因");
        // 先清该档案的设计图附件（来源校验要求档案行还在），再删关联与主表，同一事务回滚。
        attachments.deleteAttachmentsByBiz(FilmArchiveRepository.ATTACHMENT_BIZ_TYPE, filmId);
        repository.deleteRelations(filmId);
        check(repository.delete(film) == 1, 409, "档案已变化，请刷新后重试");
        repository.recordDeletion(film, user, note);
    }

    /** 启停：只改状态与留痕，不动样式、片与引用；停用后不再作为新绑定候选。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> changeStatus(long filmId, FilmCommands.StatusChange command) {
        String user = requireUser();
        check(command != null && command.expectedRevision() != null, 409, "请刷新站点后重试");
        String target = command.target() == null ? "" : command.target().trim().toUpperCase();
        check(STATUS_ACTIVE.equals(target) || STATUS_DISABLED.equals(target), 422, "目标状态只能是 ACTIVE 或 DISABLED");
        FilmArchiveRepository.Film film = repository.lock(filmId);
        check(film != null, 404, "档案不存在，请刷新列表");
        check(film.revision() == command.expectedRevision(), 409, "档案已变化，请刷新后重试");
        check(!target.equals(film.status()), 409, "档案已是该状态：" + film.status());
        String reason = optionalText(command.reason(), 300, "原因");
        check(repository.updateStatus(film, target, user) == 1, 409, "档案已变化，请刷新后重试");
        repository.recordStatus(film, target, user, reason);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("filmId", filmId);
        result.put("status", target);
        result.put("revision", film.revision() + 1);
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Long> orderedStyleIds(Map<String, Object> created) {
        Object value = created.get("styleIds");
        if (!(value instanceof List<?> list)) return List.of();
        List<Long> ids = new ArrayList<>(list.size());
        for (Object item : list) if (item instanceof Number number) ids.add(number.longValue());
        return ids;
    }

    private static String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private static String optionalText(String value, int max, String label) {
        String text = value == null ? "" : value.trim();
        if (text.length() > max) throw new BusinessException(422, label + "最多 " + max + " 字");
        return text.isEmpty() ? null : text;
    }

    private static void check(boolean ok, int code, String message) {
        if (!ok) throw new BusinessException(code, message);
    }

}
