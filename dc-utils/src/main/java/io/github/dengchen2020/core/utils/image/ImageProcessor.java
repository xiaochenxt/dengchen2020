package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * 图片处理器，支持尺寸调整、旋转、图片水印与压缩输出，纯Java实现
 *
 * @author xiaochen
 * @since 2025/10/16
 */
@NullMarked
public class ImageProcessor {

    private String outputFormat = "jpg";
    private boolean compress;
    private int width;
    private int height;
    private double rotationDegrees;
    private float compressionQuality;
    private List<ImageWatermarkConfig> imageWatermarkConfigs = new ArrayList<>();

    public static ImageProcessor create() {
        return new Builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String outputFormat = "jpg";

        /**
         * 支持的输出格式，仅支持纯Java编码的JPEG与PNG
         */
        public static final Set<String> SUPPORT_FORMATS = Set.of("jpg", "jpeg", "png");

        private int width = 0;
        private int height = 0;
        private double rotationDegrees = 0;
        private boolean compress = false;
        private float compressionQuality = 0.9f;
        private int imageWatermarkWidth = 0;
        private int imageWatermarkHeight = 0;
        private float imageWatermarkAlpha = 1.0f;
        private final List<ImageWatermarkConfig> imageWatermarkConfigs = new ArrayList<>();

        /**
         * 主图尺寸调整
         *
         * @param width  新的主图宽度
         * @param height 新的主图高度
         */
        public Builder resize(int width, int height) {
            if (width > 0 && height > 0) {
                this.width = width;
                this.height = height;
            }
            return this;
        }

        /**
         * 主图旋转，在水印处理后、压缩输出前执行
         *
         * @param degrees 顺时针旋转角度，负数表示逆时针
         */
        public Builder rotate(double degrees) {
            if (Double.isFinite(degrees)) this.rotationDegrees = degrees % 360;
            return this;
        }

        /**
         * 设置输出格式，支持jpg、jpeg、png
         */
        public Builder outputFormat(@Nullable String format) {
            if (format == null) return this;
            String formatLower = format.toLowerCase();
            if (SUPPORT_FORMATS.contains(formatLower)) this.outputFormat = formatLower;
            return this;
        }

        public Builder compress(boolean compress) {
            this.compress = compress;
            return this;
        }

        /**
         * 设置压缩质量，仅对JPEG生效
         */
        public Builder compressionQuality(float quality) {
            this.compressionQuality = quality < 0.0f ? 0.0f : (quality > 1.0f ? 0.9f : quality);
            return this;
        }

        /**
         * 水印图片尺寸宽高，影响后续设置的图片水印
         */
        public Builder imageWatermarkSize(int width, int height) {
            if (width > 0) this.imageWatermarkWidth = width;
            if (height > 0) this.imageWatermarkHeight = height;
            return this;
        }

        /**
         * 水印图片透明度，影响后续设置的图片水印
         *
         * @param alpha 透明度 0-完全透明 1-不透明
         */
        public Builder imageWatermarkAlpha(float alpha) {
            if (alpha >= 0 && alpha <= 1) this.imageWatermarkAlpha = alpha;
            return this;
        }

        /**
         * 添加图片水印（支持多次调用，每次添加一组新的图片水印）
         *
         * @param image 水印图片，支持PNG与JPEG
         * @param x     图片水印居中时X轴偏移
         * @param y     图片水印居中时Y轴偏移
         */
        public Builder imageWatermark(byte @Nullable [] image, int x, int y) {
            return imageWatermark(image, this.imageWatermarkWidth, this.imageWatermarkHeight, x, y, imageWatermarkAlpha);
        }

        /**
         * 添加图片水印（支持多次调用，每次添加一组新的图片水印）
         *
         * @param image 水印图片，支持PNG与JPEG
         * @param x     图片水印居中时X轴偏移
         * @param y     图片水印居中时Y轴偏移
         */
        public Builder imageWatermark(byte @Nullable [] image, int x, int y, int width, int height, float alpha) {
            if (image != null) {
                this.imageWatermarkConfigs.add(new ImageWatermarkConfig(image, width, height, alpha, x, y));
            }
            return this;
        }

        /**
         * 添加图片水印（支持多次调用，每次添加一组新的图片水印）
         *
         * @param image    水印图片，支持PNG与JPEG
         * @param position 图片水印位置
         * @param margin   图片水印与边缘间距
         */
        public Builder imageWatermark(byte @Nullable [] image, @Nullable WatermarkPosition position, int margin) {
            return imageWatermark(image, position, margin, this.imageWatermarkWidth, this.imageWatermarkHeight, imageWatermarkAlpha);
        }

        /**
         * 添加图片水印（支持多次调用，每次添加一组新的图片水印）
         *
         * @param image    水印图片，支持PNG与JPEG
         * @param position 图片水印位置
         * @param margin   图片水印与边缘间距
         * @param width    图片水印宽度
         * @param height   图片水印高度
         * @param alpha    图片水印透明度
         */
        public Builder imageWatermark(byte @Nullable [] image, @Nullable WatermarkPosition position, int margin,
                                      int width, int height, float alpha) {
            if (image != null && position != null) {
                this.imageWatermarkConfigs.add(new ImageWatermarkConfig(image, width, height, alpha, position, margin));
            }
            return this;
        }

        public ImageProcessor build() {
            var processor = new ImageProcessor();
            processor.width = this.width;
            processor.height = this.height;
            processor.rotationDegrees = this.rotationDegrees;
            processor.outputFormat = this.outputFormat;
            processor.compress = this.compress;
            processor.compressionQuality = this.compressionQuality;
            processor.imageWatermarkConfigs = this.imageWatermarkConfigs;
            return processor;
        }
    }

    /**
     * 水印位置
     */
    public enum WatermarkPosition {
        LEFT_TOP,
        RIGHT_TOP,
        LEFT_BOTTOM,
        RIGHT_BOTTOM,
        CENTER,
        TOP_CENTER,
        BOTTOM_CENTER,
        LEFT_CENTER,
        RIGHT_CENTER,
    }

    /**
     * 图片水印配置
     *
     * @param image    水印图片数据
     * @param width    目标宽度
     * @param height   目标高度
     * @param alpha    透明度
     * @param position 位置
     * @param margin   边缘间距（非居中生效）
     * @param offsetX  居中X偏移
     * @param offsetY  居中Y偏移
     */
    private record ImageWatermarkConfig(byte[] image, int width, int height, float alpha,
                                        WatermarkPosition position, int margin, int offsetX, int offsetY) {

        ImageWatermarkConfig(byte[] image, int width, int height, float alpha, WatermarkPosition position, int margin) {
            this(image, width, height, alpha, position, margin, 0, 0);
        }

        ImageWatermarkConfig(byte[] image, int width, int height, float alpha, int offsetX, int offsetY) {
            this(image, width, height, alpha, WatermarkPosition.CENTER, 0, offsetX, offsetY);
        }
    }

    /**
     * 处理源图片并输出，源输入流与输出流都会在方法结束时关闭
     */
    public void toStream(InputStream inputStream, OutputStream outputStream) {
        byte[] source;
        try (inputStream) {
            source = inputStream.readAllBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("源图片读取失败", e);
        }
        toStream(source, outputStream);
    }

    /**
     * 处理源图片文件并输出，输出流会在方法结束时关闭
     */
    public void toStream(File file, OutputStream outputStream) {
        byte[] source;
        try {
            source = Files.readAllBytes(file.toPath());
        } catch (IOException e) {
            throw new IllegalArgumentException("源图片读取失败", e);
        }
        toStream(source, outputStream);
    }

    /**
     * 处理源图片字节并输出，输出流会在方法结束时关闭
     *
     * @param sourceImage  源图片字节，支持PNG与JPEG
     * @param outputStream 输出流
     */
    public void toStream(byte[] sourceImage, OutputStream outputStream) {
        try (outputStream) {
            PixelImage image = ImageCodec.decode(sourceImage);
            image = process(image);
            outputStream.write(encode(image));
        } catch (IOException e) {
            throw new IllegalArgumentException("图片处理失败", e);
        }
    }

    /**
     * 处理源图片并返回Base64编码数据，输入流会在方法结束时关闭
     */
    public String toBase64(InputStream inputStream) {
        var out = new ByteArrayOutputStream(256);
        toStream(inputStream, out);
        return "data:image/" + outputFormat + ";base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /**
     * 处理源图片文件并返回Base64编码数据
     */
    public String toBase64(File file) {
        var out = new ByteArrayOutputStream(256);
        toStream(file, out);
        return "data:image/" + outputFormat + ";base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /**
     * 处理源图片字节并返回Base64编码数据
     */
    public String toBase64(byte[] sourceImage) {
        var out = new ByteArrayOutputStream(256);
        toStream(sourceImage, out);
        return "data:image/" + outputFormat + ";base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private PixelImage process(PixelImage image) {
        if (width > 0 && height > 0) {
            image = resize(image, width, height);
        }
        if (!imageWatermarkConfigs.isEmpty()) {
            addWatermarks(image);
        }
        if (rotationDegrees != 0) {
            image = rotate(image, rotationDegrees);
        }
        return image;
    }

    private byte[] encode(PixelImage image) {
        if ("png".equals(outputFormat)) {
            return PngCodec.encode(image);
        }
        return JpegEncoder.encode(image, compress ? compressionQuality : 0.9f);
    }

    /**
     * 分阶段缩小到目标尺寸，避免一次缩放导致失真
     */
    private static PixelImage resize(PixelImage source, int targetWidth, int targetHeight) {
        checkSize(targetWidth, targetHeight);
        PixelImage current = source;
        int currentWidth = current.width();
        int currentHeight = current.height();
        while (currentWidth > targetWidth * 1.8 && currentHeight > targetHeight * 1.8) {
            currentWidth = (int) Math.max(currentWidth / 1.8, targetWidth);
            currentHeight = (int) Math.max(currentHeight / 1.8, targetHeight);
            current = resizeStep(current, currentWidth, currentHeight);
        }
        return resizeStep(current, targetWidth, targetHeight);
    }

    private static PixelImage resizeStep(PixelImage source, int width, int height) {
        if (width == source.width() && height == source.height()) return source;
        int sourceWidth = source.width();
        int sourceHeight = source.height();
        int[] sourcePixels = source.pixels();
        int[] target = new int[width * height];
        double scaleX = (double) sourceWidth / width;
        double scaleY = (double) sourceHeight / height;
        for (int y = 0; y < height; y++) {
            double sourceY = (y + 0.5) * scaleY - 0.5;
            int y0 = (int) Math.floor(sourceY);
            double fy = sourceY - y0;
            int y1 = Math.min(y0 + 1, sourceHeight - 1);
            int ya = Math.max(y0, 0);
            int rowOffset = y * width;
            for (int x = 0; x < width; x++) {
                double sourceX = (x + 0.5) * scaleX - 0.5;
                int x0 = (int) Math.floor(sourceX);
                double fx = sourceX - x0;
                int x1 = Math.min(x0 + 1, sourceWidth - 1);
                int xa = Math.max(x0, 0);
                target[rowOffset + x] = interpolate(sourcePixels, sourceWidth, xa, ya, x1, y1, fx, fy);
            }
        }
        return new PixelImage(width, height, target);
    }

    /**
     * 旋转图片并自动扩展画布，避免图片被裁剪，无透明通道时以白色填充
     */
    private static PixelImage rotate(PixelImage source, double degrees) {
        int sourceWidth = source.width();
        int sourceHeight = source.height();
        double radians = Math.toRadians(degrees);
        double sin = Math.abs(Math.sin(radians));
        double cos = Math.abs(Math.cos(radians));
        if (sin < 1e-10) sin = 0;
        if (cos < 1e-10) cos = 0;
        int rotatedWidth = (int) Math.ceil(sourceWidth * cos + sourceHeight * sin);
        int rotatedHeight = (int) Math.ceil(sourceHeight * cos + sourceWidth * sin);
        checkSize(rotatedWidth, rotatedHeight);
        boolean hasAlpha = hasAlpha(source);
        int[] target = new int[rotatedWidth * rotatedHeight];
        Arrays.fill(target, hasAlpha ? 0 : 0xFFFFFFFF);
        int[] sourcePixels = source.pixels();
        double sourceCenterX = sourceWidth / 2.0;
        double sourceCenterY = sourceHeight / 2.0;
        double targetCenterX = rotatedWidth / 2.0;
        double targetCenterY = rotatedHeight / 2.0;
        double cosR = Math.cos(radians);
        double sinR = Math.sin(radians);
        for (int y = 0; y < rotatedHeight; y++) {
            double dy = y + 0.5 - targetCenterY;
            int rowOffset = y * rotatedWidth;
            for (int x = 0; x < rotatedWidth; x++) {
                double dx = x + 0.5 - targetCenterX;
                double sourceX = dx * cosR + dy * sinR + sourceCenterX - 0.5;
                double sourceY = -dx * sinR + dy * cosR + sourceCenterY - 0.5;
                if (sourceX < -1 || sourceY < -1 || sourceX >= sourceWidth || sourceY >= sourceHeight) continue;
                int x0 = (int) Math.floor(sourceX);
                int y0 = (int) Math.floor(sourceY);
                double fx = sourceX - x0;
                double fy = sourceY - y0;
                int x1 = Math.min(x0 + 1, sourceWidth - 1);
                int y1 = Math.min(y0 + 1, sourceHeight - 1);
                int xa = Math.max(x0, 0);
                int ya = Math.max(y0, 0);
                target[rowOffset + x] = interpolate(sourcePixels, sourceWidth, xa, ya, x1, y1, fx, fy);
            }
        }
        return new PixelImage(rotatedWidth, rotatedHeight, target);
    }

    /**
     * 添加多组图片水印，直接在源图像素上合成
     */
    private void addWatermarks(PixelImage source) {
        // source为解码或缩放产生的独占图像，可原地合成，避免整图复制
        int[] pixels = source.pixels();
        int mainWidth = source.width();
        int mainHeight = source.height();
        for (ImageWatermarkConfig config : imageWatermarkConfigs) {
            PixelImage watermark = ImageCodec.decode(config.image());
            if (config.width() > 0 && config.height() > 0) {
                watermark = resize(watermark, config.width(), config.height());
            }
            int watermarkWidth = watermark.width();
            int watermarkHeight = watermark.height();
            int[] position = positionOf(config.position(), mainWidth, mainHeight,
                    watermarkWidth, watermarkHeight, config.margin(), config.offsetX(), config.offsetY());
            int alpha = Math.round(config.alpha() * 255);
            blend(pixels, mainWidth, mainHeight, watermark, position[0], position[1], alpha);
        }
    }

    private static int[] positionOf(WatermarkPosition position, int mainWidth, int mainHeight,
                                    int itemWidth, int itemHeight, int margin, int offsetX, int offsetY) {
        return switch (position) {
            case LEFT_TOP -> new int[]{margin, margin};
            case RIGHT_TOP -> new int[]{mainWidth - itemWidth - margin, margin};
            case LEFT_BOTTOM -> new int[]{margin, mainHeight - itemHeight - margin};
            case RIGHT_BOTTOM -> new int[]{mainWidth - itemWidth - margin, mainHeight - itemHeight - margin};
            case CENTER -> new int[]{mainWidth / 2 - offsetX, mainHeight / 2 - offsetY};
            case TOP_CENTER -> new int[]{(mainWidth - itemWidth) / 2, margin};
            case BOTTOM_CENTER -> new int[]{(mainWidth - itemWidth) / 2, mainHeight - itemHeight - margin};
            case LEFT_CENTER -> new int[]{margin, (mainHeight - itemHeight) / 2};
            case RIGHT_CENTER -> new int[]{mainWidth - itemWidth - margin, (mainHeight - itemHeight) / 2};
        };
    }

    /**
     * 将水印按透明度合成到目标像素上
     */
    private static void blend(int[] target, int targetWidth, int targetHeight,
                              PixelImage watermark, int x, int y, int alpha) {
        if (alpha <= 0) return;
        int[] source = watermark.pixels();
        int watermarkWidth = watermark.width();
        int watermarkHeight = watermark.height();
        for (int dy = 0; dy < watermarkHeight; dy++) {
            int targetY = y + dy;
            if (targetY < 0 || targetY >= targetHeight) continue;
            int sourceRow = dy * watermarkWidth;
            int targetRow = targetY * targetWidth;
            for (int dx = 0; dx < watermarkWidth; dx++) {
                int targetX = x + dx;
                if (targetX < 0 || targetX >= targetWidth) continue;
                int pixel = source[sourceRow + dx];
                int sourceAlpha = ((pixel >>> 24) * alpha) / 255;
                if (sourceAlpha == 0) continue;
                int index = targetRow + targetX;
                if (sourceAlpha == 255) {
                    target[index] = pixel;
                    continue;
                }
                int destination = target[index];
                int inverse = 255 - sourceAlpha;
                int red = (((pixel >> 16) & 0xFF) * sourceAlpha + ((destination >> 16) & 0xFF) * inverse) / 255;
                int green = (((pixel >> 8) & 0xFF) * sourceAlpha + ((destination >> 8) & 0xFF) * inverse) / 255;
                int blue = ((pixel & 0xFF) * sourceAlpha + (destination & 0xFF) * inverse) / 255;
                target[index] = 0xFF000000 | (red << 16) | (green << 8) | blue;
            }
        }
    }

    private static int interpolate(int[] pixels, int width, int x0, int y0, int x1, int y1, double fx, double fy) {
        int p00 = pixels[y0 * width + x0];
        int p10 = pixels[y0 * width + x1];
        int p01 = pixels[y1 * width + x0];
        int p11 = pixels[y1 * width + x1];
        int alpha = interpolateChannel(p00 >>> 24, p10 >>> 24, p01 >>> 24, p11 >>> 24, fx, fy);
        int red = interpolateChannel((p00 >> 16) & 0xFF, (p10 >> 16) & 0xFF, (p01 >> 16) & 0xFF, (p11 >> 16) & 0xFF, fx, fy);
        int green = interpolateChannel((p00 >> 8) & 0xFF, (p10 >> 8) & 0xFF, (p01 >> 8) & 0xFF, (p11 >> 8) & 0xFF, fx, fy);
        int blue = interpolateChannel(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, fx, fy);
        return (alpha << 24) | (red << 16) | (green << 8) | blue;
    }

    private static int interpolateChannel(int v00, int v10, int v01, int v11, double fx, double fy) {
        double top = v00 + (v10 - v00) * fx;
        double bottom = v01 + (v11 - v01) * fx;
        return (int) Math.round(top + (bottom - top) * fy);
    }

    private static boolean hasAlpha(PixelImage image) {
        for (int pixel : image.pixels()) {
            if ((pixel >>> 24) != 0xFF) return true;
        }
        return false;
    }

    private static void checkSize(int width, int height) {
        if (width <= 0 || height <= 0 || (long) width * height > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("图片尺寸过大");
        }
    }
}
