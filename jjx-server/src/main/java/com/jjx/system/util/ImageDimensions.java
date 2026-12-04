package com.jjx.system.util;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

/** 读取图片像素宽高；非图片或读取失败返回 null，不阻断上传。 */
public final class ImageDimensions {
    private ImageDimensions() {
    }

    public static int[] read(Path path) {
        if (path == null) return null;
        try {
            BufferedImage image = ImageIO.read(path.toFile());
            if (image == null) return null;
            return new int[]{image.getWidth(), image.getHeight()};
        } catch (Exception ignored) {
            return null;
        }
    }
}
