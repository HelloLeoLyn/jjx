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
 * 白底、关闭抗锯齿、PNG 输出；按源样张原生 484×36 输出，不放大、不按 EMF frame 拉高。
 * 只生成派生预览，不修改原图，也不决定业务归属。
 */
public final class EmfPreviewRenderer {
    /** 源样张原生尺寸：484×36；不再放大，保证与源文件 1:1。 */
    public static final int PREVIEW_WIDTH = 484;
    public static final int PREVIEW_HEIGHT = 36;

    private EmfPreviewRenderer() {
    }

    /** 按文件名判断是否 EMF（大小写不敏感）。 */
    public static boolean isEmf(String fileName) {
        return fileName != null && fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".emf");
    }

    /** 渲染 PNG 字节；失败由调用方兜底，不能阻断原图上传。 */
    public static byte[] renderPng(InputStream input) throws Exception {
        HemfPicture picture = new HemfPicture(input);
        int width = PREVIEW_WIDTH;
        int height = PREVIEW_HEIGHT;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            // 线条图关闭抗锯齿：1px 细线在 1600×119 下若开抗锯齿会整体变成浅灰，肉眼几乎看不清。
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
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
