package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Base64;

/**
 * 图片工具类，基于纯Java实现的PNG与JPEG编解码
 *
 * @author xiaochen
 * @since 2023/6/8
 */
@NullMarked
public abstract class ImageUtils {

    /**
     * 将图片压缩，图片输入与输出流都会在方法结束时关闭
     *
     * @param inputStream  图片输入流，支持PNG与JPEG
     * @param quality      压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless     是否无损压缩，true输出PNG，false输出JPEG
     * @param outputStream 压缩结果输出流
     */
    public static void compression(InputStream inputStream, float quality, boolean lossless, OutputStream outputStream) {
        compression(inputStream, quality, lossless, 0, outputStream);
    }

    /**
     * 将图片压缩，lossless为true时可通过colors对PNG做调色板量化（有损减色）进一步缩小体积
     *
     * @param inputStream  图片输入流，支持PNG与JPEG
     * @param quality      压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless     是否无损压缩，true输出PNG，false输出JPEG
     * @param colors       调色板颜色数，2到256，仅当lossless为true且图片完全不透明时生效，小于等于0表示不减色
     * @param outputStream 压缩结果输出流
     */
    public static void compression(InputStream inputStream, float quality, boolean lossless, int colors, OutputStream outputStream) {
        try (inputStream; outputStream) {
            outputStream.write(ImageCodec.compress(inputStream.readAllBytes(), normalizeQuality(quality), lossless, colors));
        } catch (IOException e) {
            throw new RuntimeException("读取图片文件失败", e);
        }
    }

    /**
     * 压缩图片，输出流会在方法结束时关闭
     *
     * @param file         图片文件，支持PNG与JPEG
     * @param quality      压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless     是否无损压缩，true输出PNG，false输出JPEG
     * @param outputStream 压缩结果输出流
     */
    public static void compression(File file, float quality, boolean lossless, OutputStream outputStream) {
        compression(file, quality, lossless, 0, outputStream);
    }

    /**
     * 压缩图片，lossless为true时可通过colors对PNG做调色板量化（有损减色）进一步缩小体积
     *
     * @param file         图片文件，支持PNG与JPEG
     * @param quality      压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless     是否无损压缩，true输出PNG，false输出JPEG
     * @param colors       调色板颜色数，2到256，仅当lossless为true且图片完全不透明时生效，小于等于0表示不减色
     * @param outputStream 压缩结果输出流
     */
    public static void compression(File file, float quality, boolean lossless, int colors, OutputStream outputStream) {
        try (outputStream) {
            outputStream.write(ImageCodec.compress(Files.readAllBytes(file.toPath()), normalizeQuality(quality), lossless, colors));
        } catch (IOException e) {
            throw new RuntimeException("读取图片文件失败", e);
        }
    }

    /**
     * 将图片流转Base64，会进行压缩，输入流会在方法结束时关闭
     *
     * @param inputStream {@link InputStream}，支持PNG与JPEG
     * @param quality     压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless    是否无损压缩，true输出PNG，false输出JPEG
     * @return Base64字符串
     */
    public static String imgToBase64(InputStream inputStream, float quality, boolean lossless) {
        return imgToBase64(inputStream, quality, lossless, 0);
    }

    /**
     * 将图片流转Base64，会进行压缩，输入流会在方法结束时关闭
     *
     * @param inputStream {@link InputStream}，支持PNG与JPEG
     * @param quality     压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless    是否无损压缩，true输出PNG，false输出JPEG
     * @param colors      调色板颜色数，2到256，仅当lossless为true且图片完全不透明时生效，小于等于0表示不减色
     * @return Base64字符串
     */
    public static String imgToBase64(InputStream inputStream, float quality, boolean lossless, int colors) {
        var out = new ByteArrayOutputStream(256);
        compression(inputStream, quality, lossless, colors, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /**
     * 将图片文件转Base64，会进行压缩
     *
     * @param imageFile {@link File}，支持PNG与JPEG
     * @param quality   压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless  是否无损压缩，true输出PNG，false输出JPEG
     * @return Base64字符串
     */
    public static String imgToBase64(File imageFile, float quality, boolean lossless) {
        return imgToBase64(imageFile, quality, lossless, 0);
    }

    /**
     * 将图片文件转Base64，会进行压缩
     *
     * @param imageFile {@link File}，支持PNG与JPEG
     * @param quality   压缩质量，0到1，值越大画质越好，仅对JPEG生效
     * @param lossless  是否无损压缩，true输出PNG，false输出JPEG
     * @param colors    调色板颜色数，2到256，仅当lossless为true且图片完全不透明时生效，小于等于0表示不减色
     * @return Base64字符串
     */
    public static String imgToBase64(File imageFile, float quality, boolean lossless, int colors) {
        var out = new ByteArrayOutputStream(256);
        compression(imageFile, quality, lossless, colors, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /**
     * 与原实现保持一致：质量不小于1时按0.9处理，小于0时按0处理
     */
    private static float normalizeQuality(float quality) {
        if (quality >= 1.0f) return 0.9f;
        return Math.max(quality, 0.0f);
    }
}
