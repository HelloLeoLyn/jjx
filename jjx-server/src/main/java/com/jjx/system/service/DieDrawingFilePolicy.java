package com.jjx.system.service;

import com.jjx.common.exception.BusinessException;

import java.util.Locale;
import java.util.Set;

/**
 * 刀模图纸文件类型白名单（dev-20261211-024）。
 *
 * <p>临时上传（预上传）与附件直传两条链路共用同一份规则：刀模图纸只收 EMF/PDF/DWG/PNG/JPG。
 * 按扩展名判定——MIME 由客户端提供，不可作为拒收依据；扩展名之外不做内容嗅探。</p>
 */
public final class DieDrawingFilePolicy {
    /** 刀模图纸的附件分类。 */
    public static final String CATEGORY = "DIE_DRAWING";
    /** 刀模图纸的附件来源。 */
    public static final String SOURCE = "engineering_die";

    public static final Set<String> ALLOWED_EXTENSIONS = Set.of("emf", "pdf", "dwg", "png", "jpg", "jpeg");
    private static final String MESSAGE = "刀模图纸仅支持 EMF、PDF、DWG、PNG、JPG 格式";

    private DieDrawingFilePolicy() {
    }

    /** 只约束刀模图纸；category=DIE_DRAWING 或来源 engineering_die 时校验，其它附件不受影响。 */
    public static void check(String category, String bizType, String fileName) {
        if (!CATEGORY.equalsIgnoreCase(category) && !SOURCE.equalsIgnoreCase(bizType)) return;
        if (!ALLOWED_EXTENSIONS.contains(extension(fileName))) throw new BusinessException(MESSAGE);
    }

    /** 取小写扩展名；无扩展名返回空串（按不允许处理）。 */
    public static String extension(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
