package com.jjx.system.util;

import org.apache.poi.hemf.usermodel.HemfPicture;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * EMF 光栅化预览（dev-20261210-007）。
 * 与 scripts/java/DieEmfPreview.java 同一口径：白底、抗锯齿、最大边 4096、PNG 输出；
 * 只生成派生预览，不修改原图，也不决定业务归属。
 */
public final class EmfPreviewRenderer {
    /** 预览最大边（与补导脚本一致，避免超大 EMF 撑爆堆）。 */
    public static final int MAX_EDGE = 4096;
    private static final double MAX_SCALE = 4.0;

    private EmfPreviewRenderer() {
    }

    /** 按文件名判断是否 EMF（大小写不敏感）。 */
    public static boolean isEmf(String fileName) {
        return fileName != null && fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".emf");
    }

    /** 渲染 PNG 字节；失败由调用方兜底，不能阻断原图上传。 */
    public static byte[] renderPng(InputStream input) throws Exception {
        HemfPicture picture = new HemfPicture(input);
        Rectangle2D bounds = picture.getBounds();
        if (bounds.getWidth() <= 0 || bounds.getHeight() <= 0)
            throw new IllegalArgumentException("EMF bounds empty");
        double scale = Math.min(MAX_SCALE, MAX_EDGE / Math.max(bounds.getWidth(), bounds.getHeight()));
        int width = Math.max(1, (int) Math.ceil(bounds.getWidth() * scale));
        int height = Math.max(1, (int) Math.ceil(bounds.getHeight() * scale));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            picture.draw(graphics, new Rectangle2D.Double(0, 0, width, height));
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "PNG", output)) throw new IllegalStateException("PNG writer unavailable");
        return output.toByteArray();
    }
}
