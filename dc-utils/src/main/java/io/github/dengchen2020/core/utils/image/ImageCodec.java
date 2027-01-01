package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;

/**
 * 图片编解码入口，支持PNG与JPEG，纯Java实现
 *
 * @author xiaochen
 */
@NullMarked
abstract class ImageCodec {

    private ImageCodec() {
    }

    /**
     * 解码图片为像素数据
     *
     * @param data 图片文件字节
     * @return 像素数据
     */
    static PixelImage decode(byte[] data) {
        if (PngCodec.matches(data)) return PngCodec.decode(data);
        if (JpegDecoder.matches(data)) return JpegDecoder.decode(data);
        throw new IllegalArgumentException("不支持的图片格式，仅支持PNG与JPEG");
    }

    /**
     * 压缩图片，无损时输出PNG，有损时输出JPEG
     *
     * @param data     图片文件字节
     * @param quality  压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless 是否无损压缩
     * @return 压缩后的图片字节
     */
    public static byte[] compress(byte[] data, float quality, boolean lossless) {
        return compress(data, quality, lossless, 0);
    }

    /**
     * 压缩图片，无损时输出PNG，有损时输出JPEG
     * <p>PNG为无损格式，默认固定使用最高压缩级别；启用减色后为有损，仅处理完全不透明的图片</p>
     * <p>输出格式与输入一致时，若重编码结果不小于原图则直接返回原图，避免压缩后体积反而变大</p>
     *
     * @param data     图片文件字节
     * @param quality  压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless 是否无损压缩
     * @param colors   调色板颜色数，2到256，仅当lossless为true且图片完全不透明时生效，小于等于0表示不减色
     * @return 压缩后的图片字节
     */
    public static byte[] compress(byte[] data, float quality, boolean lossless, int colors) {
        PixelImage image = decode(data);
        boolean png = PngCodec.matches(data);
        byte[] encoded;
        if (lossless) {
            encoded = colors > 0 && png && isOpaque(image)
                    ? PngCodec.encodeIndexed(image, Math.clamp(colors, 2, 256))
                    : PngCodec.encode(image);
        } else {
            encoded = JpegEncoder.encode(image, quality);
        }
        boolean sameFormat = lossless ? png : JpegDecoder.matches(data);
        return sameFormat && encoded.length >= data.length ? data : encoded;
    }

    private static boolean isOpaque(PixelImage image) {
        for (int pixel : image.pixels()) {
            if ((pixel >>> 24) != 0xFF) return false;
        }
        return true;
    }
}
