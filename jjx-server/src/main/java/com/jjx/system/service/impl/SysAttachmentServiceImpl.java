package com.jjx.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.enums.YesNoEnum;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.domain.entity.SysAttachmentRef;
import com.jjx.system.domain.vo.AttachmentSourceVO;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.enums.AttachmentUploadState;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysOperLogMapper;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.util.EmfPreviewRenderer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 通用附件服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysAttachmentServiceImpl extends ServiceImpl<SysAttachmentMapper, SysAttachment>
        implements ISysAttachmentService {

    @Value("${file.upload.path:./upload}")
    private String uploadBasePath;

    private final SysAttachmentMapper attachmentMapper;
    private final SysAttachmentRefMapper attachmentRefMapper;
    private final ProductMapper productMapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    private final SysOperLogMapper sysOperLogMapper;
    private final ObjectMapper objectMapper;
    private final com.jjx.system.service.AttachmentAccessService attachmentAccess;
    private final com.jjx.system.service.AttachmentSourcePolicy attachmentSources;
    private final com.jjx.system.service.AttachmentRefService attachmentRefs;
    private final com.jjx.system.service.ProductCustomerDocumentService customerDocuments;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadAttachment(MultipartFile file, String bizType, Long bizId, String traceId) {
        return uploadAttachment(file, bizType, bizId, traceId, null, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadAttachment(MultipartFile file, String bizType, Long bizId, String traceId,
                                 String category, String version) {
        return uploadAttachment(file, bizType, bizId, traceId, category, version, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadAttachment(MultipartFile file, String bizType, Long bizId, String traceId,
                                 String category, String version, String remark) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }

        attachmentSources.check(bizType, bizId, true);
        // 生成存储路径：upload/{bizType}/{yyyy-MM-dd}/{uuid}.{ext}
        String originalName = file.getOriginalFilename();
        String ext = "";
        if (originalName != null && originalName.contains(".")) {
            ext = originalName.substring(originalName.lastIndexOf("."));
            if (!ext.matches("\\.[A-Za-z0-9]{1,12}")) ext = "";
        }
        String storedName = UUID.randomUUID().toString() + ext;
        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String relativePath = bizType + File.separator + dateDir + File.separator + storedName;
        String fullPath = uploadBasePath + File.separator + relativePath;

        try {
            Path dir = Paths.get(fullPath).getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            file.transferTo(Paths.get(fullPath));
        } catch (IOException e) {
            log.error("文件上传失败: {}", e.getMessage(), e);
            throw new BusinessException("文件上传失败: " + e.getMessage());
        }

        int[] imageSize = com.jjx.system.util.ImageDimensions.read(Paths.get(fullPath));
        // 保存记录
        SysAttachment attachment = new SysAttachment();
        attachment.setBizType(bizType);
        attachment.setBizId(bizId);
        attachment.setTraceId(traceId);
        attachment.setCategory(category);
        attachment.setVersion(version);
        attachment.setRemark(remark);
        attachment.setFileName(originalName != null ? originalName : "unknown");
        attachment.setFilePath(relativePath);
        attachment.setFileSize(file.getSize());
        attachment.setFileType(file.getContentType());
        attachment.setSha256(sha256OfFile(Paths.get(fullPath)));
        if (imageSize != null) { attachment.setImageWidth(imageSize[0]); attachment.setImageHeight(imageSize[1]); }
        // 刀模 EMF 原图：同一次上传派生 PNG 预览（file_role=ORIGINAL/PRINT + 同 drawing_no）。
        // 「刀模图纸」列表按 drawing_no 合并成一行：预览看 PNG、下载取 EMF（dev-20261210-007）。
        boolean emfDieDrawing = "engineering_die".equals(bizType) && EmfPreviewRenderer.isEmf(originalName);
        String drawingNo = emfDieDrawing ? "DIE-" + bizId + "-" + digestPrefix(attachment.getSha256()) : null;
        if (emfDieDrawing) {
            attachment.setFileRole("ORIGINAL");
            attachment.setDrawingNo(drawingNo);
        }
        // 新代码建档的附件标记为 BOUND（有业务归属/待建引用）；真历史行保持库默认 LEGACY 不动，
        // 这样「解绑后进入 30 天保留期」只作用于新上传，历史行继续按人工复核处理。
        attachment.setUploadState(AttachmentUploadState.BOUND);

        save(attachment);
        if (emfDieDrawing) createEmfPreview(attachment, Paths.get(fullPath), drawingNo);
        // 附件回填日志 detail：同事务提交，保证流水可见（2026-08-28）
        attachToLatestOperLog(traceId, attachment);
        log.info("附件上传成功: id={}, bizType={}, bizId={}, file={}", attachment.getId(), bizType, bizId, originalName);
        return attachment.getId();
    }

    /**
     * 计算落盘文件的 SHA-256（服务端可信；发布版本引用不可变文件用）。
     * 读已保存的物理文件，避免 MultipartFile 流被 transferTo 消耗的问题。失败返回 null（不阻断上传）。
     */
    private String sha256OfFile(Path path) {
        if (path == null) return null;
        try (InputStream in = Files.newInputStream(path)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("计算附件 SHA-256 失败: {} ({})", path, e.getMessage());
            return null;
        }
    }

    /** 由 EMF 原图派生 PNG 预览；失败只记日志，原图上传照常成功（dev-20261210-007）。 */
    private void createEmfPreview(SysAttachment original, Path originalPath, String drawingNo) {
        try (InputStream in = Files.newInputStream(originalPath)) {
            byte[] png = EmfPreviewRenderer.renderPng(in);
            String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
            String relativePath = original.getBizType() + File.separator + dateDir + File.separator
                    + UUID.randomUUID() + ".png";
            Path fullPath = Paths.get(uploadBasePath + File.separator + relativePath);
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
            int[] size = com.jjx.system.util.ImageDimensions.read(fullPath);
            if (size != null) { preview.setImageWidth(size[0]); preview.setImageHeight(size[1]); }
            preview.setUploadState(AttachmentUploadState.BOUND);
            save(preview);
            log.info("EMF 预览生成成功: originalId={}, previewId={}, drawingNo={}",
                    original.getId(), preview.getId(), drawingNo);
        } catch (Exception e) {
            log.warn("EMF 预览生成失败（原图保留）: attachmentId={}, file={}, err={}",
                    original.getId(), original.getFileName(), e.getMessage());
        }
    }

    private String previewFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) return "预览.png";
        int dot = originalName.lastIndexOf('.');
        return (dot > 0 ? originalName.substring(0, dot) : originalName) + "_预览.png";
    }

    private String digestPrefix(String sha256) {
        return sha256 == null || sha256.isBlank()
                ? UUID.randomUUID().toString().substring(0, 12) : sha256.substring(0, 12);
    }

    private String sha256OfBytes(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 上传成功后把附件回填进同 traceId 最近一条操作日志的 detail.attachments，
     * 流水行即可直接解析显示附件（前端零改动，各模块上传都走这里自动生效）。
     * 与附件入库同事务：异常抛出则上传一起回滚；查不到日志（该 traceId 无操作记录）则跳过。
     */
    private void attachToLatestOperLog(String traceId, SysAttachment attachment) {
        if (attachment == null || attachment.getId() == null
                || traceId == null || traceId.isBlank()) {
            return;
        }
        try {
            SysOperLog latest = sysOperLogMapper.selectOne(
                    Wrappers.<SysOperLog>lambdaQuery()
                            .eq(SysOperLog::getTraceId, traceId)
                            .orderByDesc(SysOperLog::getCreateTime)
                            .last("LIMIT 1"));
            if (latest == null) {
                return; // 该 traceId 还没有操作日志（如纯附件场景），跳过回填
            }
            ObjectNode node = (ObjectNode) objectMapper.readTree(
                    latest.getDetail() == null || latest.getDetail().isBlank()
                            ? "{}" : latest.getDetail());
            if (!node.has("attachments") || !node.get("attachments").isArray()) {
                node.set("attachments", objectMapper.createArrayNode());
            }
            node.withArray("attachments").add(objectMapper.createObjectNode()
                    .put("id", attachment.getId())
                    .put("fileName", attachment.getFileName() == null
                            ? "附件" + attachment.getId() : attachment.getFileName()));
            latest.setDetail(objectMapper.writeValueAsString(node));
            sysOperLogMapper.updateById(latest);
        } catch (Exception e) {
            // 事务内抛出：附件入库一起回滚，保证 detail 与附件表一致
            log.error("附件回填日志detail失败: traceId={}, attachmentId={}, err={}",
                    traceId, attachment.getId(), e.getMessage());
            throw new BusinessException("附件上传失败：日志回填异常");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Long> batchUploadAttachments(List<MultipartFile> files, String bizType, Long bizId) {
        return batchUploadAttachments(files, bizType, bizId, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Long> batchUploadAttachments(List<MultipartFile> files, String bizType, Long bizId,
                                             String category, String version) {
        List<Long> ids = new ArrayList<>();
        if (files == null) return ids;
        for (MultipartFile file : files) {
            ids.add(uploadAttachment(file, bizType, bizId, null, category, version));
        }
        return ids;
    }

    @Override
    public List<SysAttachment> getAttachmentsByTraceId(String traceId) {
        if (traceId == null || traceId.isEmpty()) return new ArrayList<>();
        LambdaQueryWrapper<SysAttachment> wrapper = new LambdaQueryWrapper<SysAttachment>()
                .eq(SysAttachment::getTraceId, traceId)
                .orderByAsc(SysAttachment::getCreateTime);
        return list(wrapper);
    }

    @Override
    public List<com.jjx.system.domain.vo.AttachmentSourceVO> getAttachmentSourcesByTraceId(String traceId) {
        Map<Long, AttachmentSourceVO> result = new LinkedHashMap<>();
        if (traceId == null || traceId.isBlank()) return new ArrayList<>();

        for (SysAttachmentRef ref : attachmentRefMapper.selectByTrace(traceId)) {
            if (result.containsKey(ref.getAttachmentId())
                    || !attachmentSources.canRead(ref.getSourceType(), ref.getSourceId())) continue;
            SysAttachment file = attachmentMapper.selectById(ref.getAttachmentId());
            if (file == null || Boolean.TRUE.equals(file.getDeleted())
                    || file.getUploadState() == AttachmentUploadState.TEMP
                    || file.getUploadState() == AttachmentUploadState.ORPHAN) continue;
            AttachmentSourceVO vo = traceSource(file);
            vo.setRefId(ref.getId());
            vo.setDocumentType(ref.getDocumentType());
            vo.setDisplayName(ref.getDisplayName());
            vo.setProductId(ref.getProductId());
            vo.setProductCode(ref.getProductCode());
            vo.setRemark(ref.getRemark());
            vo.setSortOrder(ref.getSortOrder());
            vo.setCreateBy(ref.getCreateBy());
            vo.setCreateTime(ref.getCreateTime());
            vo.setBizType(ref.getSourceType());
            vo.setBizId(ref.getSourceId());
            vo.setBizTypeName(resolveBizTypeName(ref.getSourceType()));
            vo.setSourceNo(attachmentSources.check(ref.getSourceType(), ref.getSourceId(), false));
            vo.setTraceId(traceId);
            result.put(file.getId(), vo);
        }

        // 仅无引用历史的老附件沿用旧来源；新附件及已解除引用不可回退。
        List<SysAttachment> attachments = getAttachmentsByTraceId(traceId);
        for (SysAttachment att : attachments) {
            if (result.containsKey(att.getId()) || attachmentRefMapper.countHistory(att.getId()) > 0
                    || !attachmentAccess.canRead(att)
                    || !attachmentSources.canRead(att.getBizType(), att.getBizId())) continue;
            AttachmentSourceVO vo = traceSource(att);
            vo.setBizType(att.getBizType());
            vo.setBizId(att.getBizId());
            vo.setBizTypeName(resolveBizTypeName(att.getBizType()));
            vo.setSourceNo(attachmentSources.check(att.getBizType(), att.getBizId(), false));
            result.put(att.getId(), vo);
        }
        return new ArrayList<>(result.values());
    }

    private AttachmentSourceVO traceSource(SysAttachment att) {
        AttachmentSourceVO vo = new AttachmentSourceVO();
        vo.setId(att.getId());
        vo.setRemark(att.getRemark());
        vo.setCategory(att.getCategory());
        vo.setFileName(att.getFileName());
        vo.setFileSize(att.getFileSize());
        vo.setFileType(att.getFileType());
        vo.setCreateBy(att.getCreateBy());
        vo.setCreateTime(att.getCreateTime());
        vo.setTraceId(att.getTraceId());

        return vo;
    }

    /** 业务类型 → 中文名 + 对应主表单号字段 */
    private String resolveBizTypeName(String bizType) {
        if (bizType == null) return "附件";
        switch (bizType) {
            case "quotation": return "报价单";
            case "inquiry": return "询价单";
            case "order":
            case "sales_order": return "销售订单";
            case "sample":
            case "sample_order": return "样品单";
            case "purchase": return "采购订单";
            case "purchase_order": return "采购订单";
            case "production": return "生产工单";
            case "production_order": return "生产工单";
            case "product": return "产品文件";
            default: return bizType;
        }
    }

    /** 反查来源单号：按业务类型查对应主表的单号字段 */
    private String resolveSourceNo(String bizType, Long bizId) {
        if (bizType == null || bizId == null) return null;
        String table;
        String col;
        switch (bizType) {
            case "quotation": table = "sales_quotation"; col = "quotation_no"; break;
            case "inquiry": table = "sales_inquiry"; col = "inquiry_no"; break;
            case "order":
            case "sales_order": table = "sales_order"; col = "order_no"; break;
            case "sample":
            case "sample_order": table = "sales_order"; col = "order_no"; break;
            case "purchase": table = "purchase_order"; col = "purchase_no"; break;
            case "production": table = "production_order"; col = "order_no"; break;
            case "product": table = "product"; col = "product_code"; break;
            default: return null;
        }
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT " + col + " FROM " + table + " WHERE id = ?", String.class, bizId);
        } catch (Exception e) {
            log.warn("反查来源单号失败: bizType={}, bizId={}, err={}", bizType, bizId, e.getMessage());
            return null;
        }
    }

    @Override
    public List<SysAttachment> findBySha256(String sha256, String bizType, Long bizId, Long excludeId) {
        if (sha256 == null || !sha256.matches("(?i)[0-9a-f]{64}")) {
            throw new BusinessException("sha256 必须为64位十六进制哈希");
        }
        if (bizType == null || bizType.isBlank() || bizId == null || bizId <= 0) {
            throw new BusinessException("必须指定完整的业务范围 bizType + bizId");
        }
        // MyBatis-Plus 逻辑删除过滤：回收站文件不作为可引用候选。
        return attachmentMapper.selectList(new LambdaQueryWrapper<SysAttachment>()
                .eq(SysAttachment::getSha256, sha256.toLowerCase(java.util.Locale.ROOT))
                .eq(SysAttachment::getBizType, bizType.trim())
                .eq(SysAttachment::getBizId, bizId)
                .ne(excludeId != null, SysAttachment::getId, excludeId)
                .orderByAsc(SysAttachment::getId));
    }

    @Override
    public int detectUploadedDuplicates(Long id) {
        try {
            SysAttachment uploaded = getById(id);
            if (uploaded == null || uploaded.getSha256() == null) return 0;
            return findBySha256(uploaded.getSha256(), uploaded.getBizType(), uploaded.getBizId(), id).size();
        } catch (Exception e) {
            log.warn("上传后同内容检测失败，保留上传结果: id={}", id, e);
            return 0;
        }
    }

    @Override
    public List<SysAttachment> getAttachments(String bizType, Long bizId) {
        LambdaQueryWrapper<SysAttachment> wrapper = new LambdaQueryWrapper<SysAttachment>()
                .eq(SysAttachment::getBizType, bizType)
                .eq(SysAttachment::getBizId, bizId)
                .apply("(NOT EXISTS (SELECT 1 FROM sys_attachment_ref r WHERE r.attachment_id=sys_attachment.id AND r.source_type={0} AND r.source_id={1}) OR EXISTS (SELECT 1 FROM sys_attachment_ref r WHERE r.attachment_id=sys_attachment.id AND r.source_type={0} AND r.source_id={1} AND r.deleted=0))", attachmentSources.canonical(bizType), bizId)
                .orderByAsc(SysAttachment::getSortOrder)
                .orderByAsc(SysAttachment::getCreateTime);
        return list(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadProductFile(MultipartFile file, String productCode, String category, String version) {
        return uploadProductFile(file, productCode, category, version, null, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long uploadProductFile(MultipartFile file, String productCode, String category, String version,
                                  String drawingNo, String drawingName, String fileRole) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }
        if (productCode == null || productCode.trim().isEmpty()) {
            throw new BusinessException("产品编码不能为空");
        }
        if (category == null || category.trim().isEmpty()) {
            throw new BusinessException("文件类别不能为空");
        }
        // 校验产品存在
        Product product = productMapper.selectOne(
                new LambdaQueryWrapper<Product>().eq(Product::getProductCode, productCode.trim()));
        if (product == null) {
            throw new BusinessException("产品不存在: " + productCode);
        }

        attachmentSources.check("product", product.getProductId(), true);
        lockProduct(product.getProductId());
        drawingNo = optionalText(drawingNo, 80, "图纸编号");
        drawingName = optionalText(drawingName, 120, "图纸名称");
        version = optionalText(version, 50, "版本");
        fileRole = optionalText(fileRole, 20, "文件用途");
        List<SysAttachment> drawingFiles = new ArrayList<>();
        if (drawingNo != null) {
            drawingNo = drawingNo.toUpperCase(java.util.Locale.ROOT);
            version = requiredText(version, 50, "版本").toUpperCase(java.util.Locale.ROOT);
            fileRole = validateRole(fileRole, file);
            drawingFiles = drawingFiles(product.getProductId(), drawingNo);
            validateDrawingFile(drawingFiles, null, category.trim(), version, fileRole);
            if (drawingName == null) drawingName = drawingFiles.isEmpty() ? drawingNo : drawingFiles.get(0).getDrawingName();
        } else if (fileRole != null || drawingName != null) {
            throw new BusinessException("填写图纸编号后才能关联文件用途及图纸名称");
        }

        // 存储：upload/product/{产品编码}/{类别}/{yyyy-MM-dd}/{原始文件名}（工程部习惯保留原名，重名加序号）
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.trim().isEmpty()) {
            originalName = "unknown";
        }
        for (String segment : List.of(productCode.trim(), category.trim(), originalName)) {
            if (segment.contains("/") || segment.contains("\\") || segment.equals(".") || segment.equals(".."))
                throw new BusinessException("文件名、产品编码或类别包含非法路径字符");
        }
        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + File.separator + UUID.randomUUID();
        String relativePath = "product" + File.separator + productCode.trim() + File.separator
                + category.trim() + File.separator + dateDir + File.separator + originalName;
        String fullPath = uploadBasePath + File.separator + relativePath;

        // 重名处理：追加序号 (1)/(2)...
        Path target = Paths.get(fullPath);
        if (Files.exists(target)) {
            int dot = originalName.lastIndexOf('.');
            String stem = dot > 0 ? originalName.substring(0, dot) : originalName;
            String ext = dot > 0 ? originalName.substring(dot) : "";
            int idx = 1;
            while (Files.exists(target)) {
                relativePath = "product" + File.separator + productCode.trim() + File.separator
                        + category.trim() + File.separator + dateDir + File.separator
                        + stem + "(" + idx + ")" + ext;
                target = Paths.get(uploadBasePath + File.separator + relativePath);
                idx++;
            }
        }

        try {
            Path dir = target.getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            file.transferTo(target);
        } catch (IOException e) {
            log.error("产品文件上传失败: {}", e.getMessage(), e);
            throw new BusinessException("产品文件上传失败: " + e.getMessage());
        }

        SysAttachment attachment = new SysAttachment();
        attachment.setBizType("product");
        attachment.setBizId(product.getProductId());
        attachment.setCategory(category.trim());
        attachment.setVersion(version);
        attachment.setDrawingNo(drawingNo);
        attachment.setDrawingName(drawingName);
        attachment.setFileRole(fileRole);
        final String uploadedVersion = version;
        attachment.setIsCurrent(drawingFiles.stream().anyMatch(a -> sameVersion(a, uploadedVersion) && yes(a.getIsCurrent()))
                ? YesNoEnum.YES.getCode() : YesNoEnum.NO.getCode());
        attachment.setFileName(originalName);
        attachment.setFilePath(relativePath);
        attachment.setFileSize(file.getSize());
        attachment.setFileType(file.getContentType());
        attachment.setSha256(sha256OfFile(target));
        // 同上：产品文件属新代码建档，标 BOUND，解绑后才会进入 30 天保留期。
        attachment.setUploadState(AttachmentUploadState.BOUND);

        save(attachment);
        log.info("产品文件上传成功: id={}, productCode={}, category={}, file={}",
                attachment.getId(), productCode, category, originalName);
        return attachment.getId();
    }

    @Override
    public List<SysAttachment> getProductFiles(String productCode) {
        if (productCode == null || productCode.trim().isEmpty()) {
            return new ArrayList<>();
        }
        Product product = productMapper.selectOne(
                new LambdaQueryWrapper<Product>().eq(Product::getProductCode, productCode.trim()));
        if (product == null) {
            return new ArrayList<>();
        }
        return list(new LambdaQueryWrapper<SysAttachment>()
                .eq(SysAttachment::getBizType, "product")
                .eq(SysAttachment::getBizId, product.getProductId())
                .orderByAsc(SysAttachment::getCategory)
                .orderByDesc(SysAttachment::getCreateTime));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteAttachment(Long id) {
        SysAttachment attachment = attachmentMapper.selectActiveForUpdate(id);
        if (attachment == null) throw new BusinessException("附件不存在: " + id);
        if (attachment.getBizType() == null || attachment.getBizType().isBlank() || attachment.getBizId() == null) {
            // TEMP/未绑定业务来源（biz_type 可空，V1-A 起）：走引用接口解除，不按业务来源删除。
            throw new BusinessException("附件未绑定业务来源（临时或仅引用），请通过 /system/attachment/refs/{refId} 解除: " + id);
        }
        String source = attachmentSources.canonical(attachment.getBizType());
        attachmentSources.check(source, attachment.getBizId(), true);
        attachmentAccess.checkUnlink(attachment);
        var active = jdbcTemplate.queryForList("SELECT id,source_type,source_id,product_id FROM sys_attachment_ref WHERE attachment_id=? AND deleted=0 FOR UPDATE", id);
        if (!active.isEmpty()) {
            var matching = active.stream().filter(r -> source.equals(r.get("source_type"))
                && attachment.getBizId().equals(((Number) r.get("source_id")).longValue())).toList();
            if (matching.size() != 1) throw new BusinessException("附件具有多个引用上下文，请使用refId解除指定引用");
            attachmentRefs.unlink(((Number) matching.get(0).get("id")).longValue());
            return true;
        }
        Long history = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_attachment_ref WHERE attachment_id=?", Long.class, id);
        if (history != null && history > 0) return true;
        // Not yet backfilled legacy rows retain old recycle semantics; physical deletion remains disabled.
        jdbcTemplate.update("UPDATE sys_attachment SET expires_at=DATE_ADD(NOW(),INTERVAL 30 DAY) WHERE id=?", id);
        return attachmentMapper.logicalDelete(id) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteAttachmentsByBiz(String bizType, Long bizId) {
        attachmentSources.check(bizType, bizId, true);
        List<SysAttachment> list = getAttachments(bizType, bizId);
        for (SysAttachment attachment : list) {
            deleteAttachment(attachment.getId());
        }
        return true;
    }

    @Override
    public List<SysAttachment> getRecycled() {
        return attachmentMapper.selectRecycled();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean restoreAttachment(Long id) {
        cn.dev33.satoken.stp.StpUtil.checkRole("admin");
        SysAttachment recycled = attachmentMapper.selectRecycled().stream()
                .filter(a -> a.getId().equals(id)).findFirst().orElse(null);
        if (recycled == null) {
            throw new BusinessException("回收站中不存在该附件: " + id);
        }
        if (recycled.getBizType() == null || recycled.getBizType().isBlank() || recycled.getBizId() == null) {
            // 无业务来源（TEMP 或仅引用）：清理口径 A 把这类行标记删除进回收站，恢复只回写 deleted 标记，
            // 不做业务来源校验（原校验会让口径 A 的清理不可逆，2026-10-14 实测恢复报错）。
            return attachmentMapper.restore(id) > 0;
        }
        attachmentSources.check(recycled.getBizType(), recycled.getBizId(), true);
        if ("product".equals(recycled.getBizType()) && recycled.getDrawingNo() != null) {
            lockProduct(recycled.getBizId());
            validateDrawingFile(drawingFiles(recycled.getBizId(), recycled.getDrawingNo()), null,
                    recycled.getCategory(), recycled.getVersion(), recycled.getFileRole());
            if (attachmentMapper.restore(id) <= 0) return false;
            // 恢复文件不恢复现行/下发资格，需重新明确版本并下发。
            return update(Wrappers.<SysAttachment>lambdaUpdate().eq(SysAttachment::getId, id)
                    .set(SysAttachment::getIsCurrent, YesNoEnum.NO.getCode()).set(SysAttachment::getReleased, YesNoEnum.NO.getCode())
                    .set(SysAttachment::getReleasedAt, null).set(SysAttachment::getReleasedBy, null));
        }
        return attachmentMapper.restore(id) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean permanentDelete(Long id) {
        throw new BusinessException("物理删除已禁用（V1-A 删除守卫）；请用 /system/attachment/refs/cleanup-apply 移入回收站（可恢复）");
    }

    @Override
    public int permanentDeleteExpired(int days) {
        throw new BusinessException("物理删除已禁用（V1-A 删除守卫）；过期附件请用 /system/attachment/refs/cleanup-apply 移入回收站（可恢复）");
    }

    /** 客供资料按有效附件引用归集，页面与规范发布共用查询。 */
    public List<Map<String, Object>> customerDocs(Long productId) {
        return customerDocuments.list(productId);
    }

    @Override
    public String getAttachmentFilePath(Long id) {
        SysAttachment attachment = getById(id);
        if (attachment == null) {
            throw new BusinessException("附件不存在: " + id);
        }
        attachmentAccess.checkRead(attachment);
        return uploadBasePath + File.separator + attachment.getFilePath();
    }

    /** 产品行锁统一串行化同一产品的版本操作，避免并发产生两个现行版本。 */
    private void lockProduct(Long productId) {
        jdbcTemplate.queryForObject("SELECT product_id FROM product WHERE product_id = ? FOR UPDATE", Long.class, productId);
    }

    private SysAttachment lockedProductFile(Long id) {
        SysAttachment file = getById(id);
        if (file == null) throw new BusinessException("产品文件不存在");
        // 归属按引用表判定（source_type='product'），不再依赖已废弃的 biz_type/biz_id（dev-20261014-016 第3项）
        Long productId = requireProductId(id);
        lockProduct(productId);
        file = attachmentMapper.selectActiveForUpdate(id);
        if (file == null) throw new BusinessException("产品文件已删除，请刷新");
        return file;
    }

    /** 附件所属产品 id（引用表 source_type='product' 的 product_id）；查不到则报错。 */
    private Long requireProductId(Long attachmentId) {
        Long productId = productIdOf(attachmentId);
        if (productId == null) throw new BusinessException("产品文件不存在");
        return productId;
    }

    /** 附件所属产品 id（引用表 source_type='product'）；无有效引用则返回 null。不依赖 biz_type/biz_id。 */
    private Long productIdOf(Long attachmentId) {
        if (attachmentId == null) return null;
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT product_id FROM sys_attachment_ref WHERE attachment_id=? AND source_type='product' AND product_id IS NOT NULL AND deleted=0 ORDER BY id LIMIT 1",
                Long.class, attachmentId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private List<SysAttachment> drawingFiles(Long productId, String drawingNo) {
        return attachmentMapper.selectDrawingForUpdate(productId, drawingNo);
    }

    private boolean yes(Integer value) { return YesNoEnum.YES.getCode().equals(value); }

    /** 是否被任一作业规范发布版本引用（DRAWING 条目的 source_id = 附件ID；dev-20261011-034）。 */
    private boolean referencedByWorkSpecVersion(Long attachmentId) {
        if (attachmentId == null) return false;
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_work_spec_item i "
                        + "JOIN product_work_spec_version v ON v.id = i.spec_version_id AND v.deleted = 0 "
                        + "WHERE i.resource_type = 'DRAWING' AND i.source_id = ?",
                Long.class, attachmentId);
        return count != null && count > 0;
    }

    private boolean sameVersion(SysAttachment file, String version) { return java.util.Objects.equals(file.getVersion(), version); }
    private String optionalText(String value, int max, String label) {
        if (value == null || value.trim().isEmpty()) return null;
        String text = value.trim();
        if (text.length() > max) throw new BusinessException(label + "不能超过" + max + "个字符");
        return text;
    }
    private String requiredText(String value, int max, String label) {
        String text = optionalText(value, max, label);
        if (text == null) throw new BusinessException(label + "不能为空");
        return text;
    }
    private String validateRole(String value, MultipartFile file) {
        if (!"ORIGINAL".equals(value) && !"PRINT".equals(value)) throw new BusinessException("请选择原稿或预览打印件");
        if ("PRINT".equals(value)) {
            String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(java.util.Locale.ROOT);
            String mime = file.getContentType() == null ? "" : file.getContentType();
            if (!(mime.startsWith("image/") || mime.equals("application/pdf") || name.matches(".*\\.(pdf|png|jpg|jpeg|gif|bmp|webp|svg)$"))) {
                throw new BusinessException("预览打印件仅支持PDF或图片；其他格式请选择工程原稿");
            }
        }
        return value;
    }
    private void validateDrawingFile(List<SysAttachment> files, Long excludeId, String category, String version, String role) {
        for (SysAttachment file : files) {
            if (file.getId().equals(excludeId)) continue;
            if (!java.util.Objects.equals(file.getCategory(), category)) throw new BusinessException("同一图纸编号的文件类别必须一致");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateDrawingMetadata(Long id, String drawingNo, String drawingName, String version, String fileRole, String category) {
        SysAttachment file = lockedProductFile(id);
        Long productId = requireProductId(id);
        category = optionalText(category, 50, "文件类别");
        if (category == null) category = file.getCategory();
        drawingNo = requiredText(drawingNo, 80, "图纸编号").toUpperCase(java.util.Locale.ROOT);
        drawingName = optionalText(drawingName, 120, "图纸名称");
        version = requiredText(version, 50, "版本").toUpperCase(java.util.Locale.ROOT);
        if (!"ORIGINAL".equals(fileRole) && !"PRINT".equals(fileRole)) throw new BusinessException("请选择文件用途");
        if ("PRINT".equals(fileRole)) {
            String name = file.getFileName().toLowerCase(java.util.Locale.ROOT);
            String mime = file.getFileType() == null ? "" : file.getFileType();
            if (!(mime.startsWith("image/") || mime.equals("application/pdf") || name.matches(".*\\.(pdf|png|jpg|jpeg|gif|bmp|webp|svg)$"))) {
                throw new BusinessException("预览打印件仅支持PDF或图片");
            }
        }
        if (yes(file.getReleased())) throw new BusinessException("已下发文件请先撤回，再修改图纸关联");
        if (file.getDrawingNo() != null && yes(file.getIsCurrent()) &&
                (!file.getDrawingNo().equals(drawingNo) || !sameVersion(file, version) || !java.util.Objects.equals(file.getFileRole(), fileRole) || !java.util.Objects.equals(file.getCategory(), category))) {
            throw new BusinessException("现行版本请上传新版本，不直接修改图纸关联");
        }
        List<SysAttachment> files = drawingFiles(productId, drawingNo);
        validateDrawingFile(files, id, category, version, fileRole);
        final String targetVersion = version;
        boolean otherVersionCurrent = files.stream().anyMatch(a -> !a.getId().equals(id) && yes(a.getIsCurrent()) && !sameVersion(a, targetVersion));
        // 归集旧文件时，以目标图纸既有现行版本为准，不把旧文件的独立标记带入另一个版本。
        boolean current = (yes(file.getIsCurrent()) && !otherVersionCurrent)
                || files.stream().anyMatch(a -> sameVersion(a, targetVersion) && yes(a.getIsCurrent()));
        // 同一版本的配套文件同步现行，避免绑定后只有原稿或只有PDF现行。
        if (current) {
            List<Long> syncIds = files.stream().filter(a -> sameVersion(a, targetVersion)).map(SysAttachment::getId).toList();
            if (!syncIds.isEmpty()) update(Wrappers.<SysAttachment>lambdaUpdate().in(SysAttachment::getId, syncIds)
                    .set(SysAttachment::getIsCurrent, YesNoEnum.YES.getCode()));
        }
        return update(Wrappers.<SysAttachment>lambdaUpdate().eq(SysAttachment::getId, id)
                .set(SysAttachment::getDrawingNo, drawingNo).set(SysAttachment::getDrawingName, drawingName == null ? drawingNo : drawingName)
                .set(SysAttachment::getCategory, category)
                .set(SysAttachment::getVersion, version).set(SysAttachment::getFileRole, fileRole)
                .set(SysAttachment::getIsCurrent, current ? YesNoEnum.YES.getCode() : YesNoEnum.NO.getCode()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean setCurrentAttachment(Long id) {
        SysAttachment file = lockedProductFile(id);
        if (file.getDrawingNo() == null || file.getDrawingNo().isBlank()) {
            // 未归集历史文件各自独立，不能再按类别清除其他图纸。
            return update(Wrappers.<SysAttachment>lambdaUpdate().eq(SysAttachment::getId, id)
                    .set(SysAttachment::getIsCurrent, YesNoEnum.YES.getCode()));
        }
        Long productId = requireProductId(id);
        List<SysAttachment> files = drawingFiles(productId, file.getDrawingNo());
        boolean alreadyCurrent = files.stream().filter(a -> sameVersion(a, file.getVersion())).allMatch(a -> yes(a.getIsCurrent()));
        if (alreadyCurrent) return true;
        List<Long> drawingIds = files.stream().map(SysAttachment::getId).toList();
        if (!drawingIds.isEmpty()) update(Wrappers.<SysAttachment>lambdaUpdate().in(SysAttachment::getId, drawingIds)
                .set(SysAttachment::getIsCurrent, YesNoEnum.NO.getCode()));
        // 恢复历史版本为现行也必须重新下发；其他历史版本保留原下发信息。
        List<Long> versionIds = files.stream().filter(a -> sameVersion(a, file.getVersion())).map(SysAttachment::getId).toList();
        if (versionIds.isEmpty()) versionIds = List.of(id);
        return update(Wrappers.<SysAttachment>lambdaUpdate().in(SysAttachment::getId, versionIds)
                .set(SysAttachment::getIsCurrent, YesNoEnum.YES.getCode())
                .set(SysAttachment::getReleased, YesNoEnum.NO.getCode()).set(SysAttachment::getReleasedAt, null)
                .set(SysAttachment::getReleasedBy, null));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean setReleased(Long id, boolean released) {
        SysAttachment file = lockedProductFile(id);
        Long productId = requireProductId(id);
        List<SysAttachment> versionFiles = file.getDrawingNo() == null || file.getDrawingNo().isBlank()
                ? java.util.Collections.singletonList(file)
                : drawingFiles(productId, file.getDrawingNo()).stream().filter(a -> sameVersion(a, file.getVersion())).toList();
        if (released && versionFiles.stream().anyMatch(a -> !yes(a.getIsCurrent()))) {
            throw new BusinessException("只有现行版本可以下发，请先设为现行");
        }
        String operator = released ? String.valueOf(cn.dev33.satoken.stp.StpUtil.getLoginId()) : null;
        // 补件下发只更新新增成员，保留已下发文件的时间与操作人；撤回仍作用于整版。
        List<Long> ids = versionFiles.stream().filter(a -> !released || !yes(a.getReleased())).map(SysAttachment::getId).toList();
        if (ids.isEmpty()) return true;
        return update(Wrappers.<SysAttachment>lambdaUpdate().in(SysAttachment::getId, ids)
                .set(SysAttachment::getReleased, released ? YesNoEnum.YES.getCode() : YesNoEnum.NO.getCode())
                .set(SysAttachment::getIsControlled, YesNoEnum.YES.getCode())
                .set(SysAttachment::getReleasedAt, released ? LocalDateTime.now() : null)
                .set(SysAttachment::getReleasedBy, operator));
    }
}
