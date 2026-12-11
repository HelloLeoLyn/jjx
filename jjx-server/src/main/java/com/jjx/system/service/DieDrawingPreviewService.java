package com.jjx.system.service;

import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.enums.AttachmentUploadState;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.util.EmfPreviewRenderer;
import com.jjx.system.util.ImageDimensions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 刀模 EMF 原图 → PNG 预览的唯一入口。
 *
 * <p>直传链路（dev-20261210-007）在上传时派生；预上传链路（dev-20261211-024）在上传时还不知道 dieId，
 * 于绑定 engineering_die 时补派生。两条链路共用 {@link #createPreview}，避免同一规则两份实现。
 * 预览只做派生展示：渲染失败只记日志，不阻断上传或绑定。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DieDrawingPreviewService {
    /** 预览最大边与补导脚本一致，避免超大 EMF 撑爆堆。 */

    private final SysAttachmentMapper files;
    private final JdbcTemplate jdbc;

    @Value("${file.upload.path:./upload}")
    private String uploadBasePath;

    /** 按文件名判断是否 EMF（大小写不敏感）；预上传文件落盘名为 uuid.bin，必须看原始文件名。 */
    public static boolean isEmf(String fileName) {
        return EmfPreviewRenderer.isEmf(fileName);
    }

    /** 图纸编号：DIE-{dieId}-{sha256 前 12 位}；无 sha256 时退化为随机段，保证仍可成组。 */
    public static String drawingNo(Long dieId, String sha256) {
        return "DIE-" + dieId + "-" + digestPrefix(sha256);
    }

    /** 直传链路：原图已落盘，按给定路径派生预览。 */
    public void createPreview(SysAttachment original, Path originalPath, String drawingNo) {
        try (InputStream in = Files.newInputStream(originalPath)) {
            byte[] png = EmfPreviewRenderer.renderPng(in);
            String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            String relativePath = original.getBizType() + "/" + dateDir + "/" + UUID.randomUUID() + ".png";
            Path fullPath = Paths.get(uploadBasePath).resolve(relativePath);
            Path dir = fullPath.getParent();
            if (dir != null) Files.createDirectories(dir);
            Files.write(fullPath, png);
            SysAttachment preview = new SysAttachment();
            preview.setBizType(original.getBizType());
            preview.setBizId(original.getBizId());
            preview.setTraceId(original.getTraceId());
            preview.setCategory(original.getCategory());
            preview.setVersion(original.getVersion());
            preview.setDrawingNo(drawingNo);
            preview.setDrawingName(original.getFileName());
            preview.setFileRole("PRINT");
            preview.setFileName(previewFileName(original.getFileName()));
            preview.setFilePath(relativePath);
            preview.setFileSize((long) png.length);
            preview.setFileType("image/png");
            preview.setSha256(sha256OfBytes(png));
            int[] size = ImageDimensions.read(fullPath);
            if (size != null) {
                preview.setImageWidth(size[0]);
                preview.setImageHeight(size[1]);
            }
            preview.setUploadState(AttachmentUploadState.BOUND);
            files.insert(preview);
            log.info("刀模 EMF 预览生成成功: originalId={}, previewId={}, drawingNo={}",
                    original.getId(), preview.getId(), drawingNo);
        } catch (Exception e) {
            log.warn("刀模 EMF 预览生成失败（原图保留）: attachmentId={}, file={}, err={}",
                    original.getId(), original.getFileName(), e.getMessage());
        }
    }

    /**
     * 绑定链路：TEMP 文件落盘名是 uuid.bin，用原始文件名判断 EMF。
     * 先把原图补齐 file_role=ORIGINAL 与 drawing_no，再派生 PRINT 预览，
     * 让「刀模图纸」抽屉按 drawing_no 合并成一行（原图下载、预览看 PNG）。
     */
    public void ensurePreview(SysAttachment original, Long dieId) {
        if (original == null || dieId == null || !isEmf(original.getFileName())) return;
        String drawingNo = drawingNo(dieId, original.getSha256());
        original.setFileRole("ORIGINAL");
        original.setDrawingNo(drawingNo);
        jdbc.update("UPDATE sys_attachment SET file_role=?,drawing_no=? WHERE id=?",
                "ORIGINAL", drawingNo, original.getId());
        if (previewExists(drawingNo)) return;
        Path path = Paths.get(uploadBasePath).resolve(original.getFilePath());
        createPreview(original, path, drawingNo);
    }

    private boolean previewExists(String drawingNo) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_attachment WHERE drawing_no=? AND file_role='PRINT' AND deleted=0",
                Long.class, drawingNo);
        return count != null && count > 0;
    }

    private static String previewFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) return "预览.png";
        int dot = originalName.lastIndexOf('.');
        return (dot > 0 ? originalName.substring(0, dot) : originalName) + "_预览.png";
    }

    private static String digestPrefix(String sha256) {
        return sha256 == null || sha256.isBlank()
                ? UUID.randomUUID().toString().substring(0, 12) : sha256.substring(0, 12);
    }

    private static String sha256OfBytes(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
