package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;

/**
 * 图片像素容器，按ARGB存储
 *
 * @param width  图片宽度
 * @param height 图片高度
 * @param pixels ARGB像素数组，长度为width * height
 * @author xiaochen
 */
@NullMarked
record PixelImage(int width, int height, int[] pixels) {

    public PixelImage {
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("图片宽高必须大于0");
        }
        if (pixels.length != width * height) {
            throw new IllegalArgumentException("像素数组长度与图片宽高不匹配");
        }
    }
}
