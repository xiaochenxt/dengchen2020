package io.github.dengchen2020.core.utils.image;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.ChecksumException;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.FormatException;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.NotFoundException;
import com.google.zxing.Reader;
import com.google.zxing.Result;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 二维码生成器，支持自定义logo大小比例和颜色设置，纯Java实现
 *
 * @author xiaochen
 * @since 2025/10/16
 */
public class QRCodeGenerator {

    /**
     * 创建二维码读取器，{@link QRCodeReader#reset()} 实现为空，证明是线程安全的，可单例使用
     */
    public static final QRCodeReader reader = new QRCodeReader();

    private BarcodeFormat format;
    private int width;
    private int height;
    private byte[] logo;
    private float logoScale;
    private int patternColor;
    private int backgroundColor;
    private int logoBorderColor;
    private ErrorCorrectionLevel errorLevel;
    private String charset;
    private int margin;
    private Map<EncodeHintType, Object> hints;

    /**
     * 静态工厂方法：初始化生成器并设置核心内容
     *
     * @return 生成器实例，用于链式配置
     */
    public static QRCodeGenerator create() {
        return new Builder().build();
    }

    /**
     * 构建器
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 从输入流中解析二维码内容，完成后会自动关闭输入流
     *
     * @param inputStream 图片输入流，支持PNG与JPEG
     * @return 二维码内容
     */
    public static String decode(InputStream inputStream) {
        try (inputStream) {
            return decode(inputStream.readAllBytes(), null);
        } catch (IOException e) {
            throw new IllegalArgumentException("二维码输入流读取失败", e);
        }
    }

    /**
     * 从图片字节中解析二维码内容
     *
     * @param imageData 图片字节，支持PNG与JPEG
     * @param hints     解码提示
     * @return 二维码内容
     */
    public static String decode(byte[] imageData, @Nullable Map<DecodeHintType, ?> hints) {
        PixelImage image = ImageCodec.decode(imageData);
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(image.width(), image.height(), image.pixels())));
            Result result = hints == null ? reader.decode(bitmap) : reader.decode(bitmap, hints);
            return result.getText();
        } catch (NotFoundException e) {
            throw new IllegalArgumentException("未识别到有效二维码");
        } catch (ChecksumException | FormatException e) {
            throw new IllegalArgumentException("二维码码识别失败或已损坏");
        }
    }

    /**
     * 当图片不是二维码，而是其它的条形码格式时，可使用对应的读取器解析出内容
     *
     * @param imageData 图片字节，支持PNG与JPEG
     * @param reader    读取器，通过查看{@link Reader#reset()} 的实现是否是空实现，如果是空实现，说明没有内部状态，是线程安全的，此时可单例传递
     * @param hints     解码提示
     * @return 条形码内容
     */
    public static String decode(byte[] imageData, Reader reader, @Nullable Map<DecodeHintType, ?> hints) {
        PixelImage image = ImageCodec.decode(imageData);
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(image.width(), image.height(), image.pixels())));
            Result result = hints == null ? reader.decode(bitmap) : reader.decode(bitmap, hints);
            return result.getText();
        } catch (NotFoundException e) {
            throw new IllegalArgumentException("未识别到有效条形码");
        } catch (ChecksumException | FormatException e) {
            throw new IllegalArgumentException("条形码识别失败或已损坏");
        } finally {
            // 无论成功与否都清理读取器内部状态
            reader.reset();
        }
    }

    public static class Builder {
        private BarcodeFormat format = BarcodeFormat.QR_CODE;
        private int width = 200;
        private int height = 200;
        private byte[] logo;
        private float logoScale = 0.4f;
        private int patternColor = 0xFF000000;
        private int backgroundColor = 0xFFFFFFFF;
        private int logoBorderColor = 0xFFFFFFFF;
        private ErrorCorrectionLevel errorLevel = ErrorCorrectionLevel.Q;
        private String charset = "UTF-8";
        private int margin = 0;
        private Map<EncodeHintType, Object> hints;

        /**
         * 设置条形码/二维码格式（默认QR_CODE）
         */
        public Builder format(BarcodeFormat format) {
            this.format = format;
            return this;
        }

        /**
         * 设置正方形尺寸（宽=高）
         */
        public Builder size(int size) {
            if (size <= 0) return this;
            this.width = size;
            this.height = size;
            return this;
        }

        /**
         * 分别设置宽和高（非正方形场景）
         */
        public Builder size(int width, int height) {
            if (width <= 0 || height <= 0) return this;
            this.width = width;
            this.height = height;
            return this;
        }

        /**
         * 设置logo
         *
         * @param logoPath 类路径下的logo资源路径
         */
        public Builder logoPath(String logoPath) {
            try (InputStream inputStream = getClass().getResourceAsStream(logoPath)) {
                if (inputStream == null) return this;
                this.logo = inputStream.readAllBytes();
            } catch (IOException e) {
                throw new IllegalArgumentException("logo资源读取失败" + logoPath, e);
            }
            return this;
        }

        /**
         * 设置logo，支持PNG与JPEG
         */
        public Builder logo(byte[] logoData) {
            this.logo = logoData;
            return this;
        }

        /**
         * 定义了二维码标准中规定的四种纠错等级：</br>
         * L：约 7% 的纠错能力，适用于数据量较大但对可靠性要求不高的场景 </br>
         * M：约 15% 的纠错能力，是默认的中等纠错等级 </br>
         * Q：约 25% 的纠错能力，适用于对可靠性有较高要求的场景 </br>
         * H：约 30% 的纠错能力，提供最高级别的容错，即使二维码部分被遮挡或损坏也能识别 </br>
         * 默认：Q
         */
        public Builder errorLevel(ErrorCorrectionLevel errorLevel) {
            this.errorLevel = errorLevel;
            return this;
        }

        /**
         * 设置字符集（默认UTF-8）
         */
        public Builder charset(String charset) {
            this.charset = charset;
            return this;
        }

        /**
         * 设置边距（默认0，不能为负）
         */
        public Builder margin(int margin) {
            if (margin < 0) return this;
            this.margin = margin;
            return this;
        }

        /**
         * 设置logo相对于二维码的比例（0-1之间，默认0.4）
         */
        public Builder logoScale(float scale) {
            if (scale <= 0 || scale >= 1) return this;
            this.logoScale = scale;
            return this;
        }

        /**
         * 设置图案颜色（ARGB格式，如0xFFFF0000=红色）
         */
        public Builder patternColor(int color) {
            this.patternColor = color;
            return this;
        }

        /**
         * 设置背景颜色（ARGB格式，如0xFF00FF00=绿色）
         */
        public Builder backgroundColor(int color) {
            this.backgroundColor = color;
            return this;
        }

        /**
         * 设置logo边框颜色（ARGB格式）
         */
        public Builder logoBorderColor(int color) {
            this.logoBorderColor = color;
            return this;
        }

        /**
         * 设置生成提示
         */
        public Builder hints(Map<EncodeHintType, Object> hints) {
            this.hints = hints;
            return this;
        }

        public QRCodeGenerator build() {
            var generator = new QRCodeGenerator();
            generator.format = format;
            generator.width = width;
            generator.height = height;
            generator.logo = logo;
            generator.logoScale = logoScale;
            generator.patternColor = patternColor;
            generator.backgroundColor = backgroundColor;
            generator.logoBorderColor = logoBorderColor;
            generator.errorLevel = errorLevel;
            generator.charset = charset;
            generator.margin = margin;
            generator.hints = hints;
            return generator;
        }
    }

    /**
     * 生成内容为{@code text}的二维码并写入输出流，输出PNG格式
     */
    public void generate(String text, OutputStream outputStream) {
        if (text == null) throw new IllegalArgumentException("未设置二维码内容");
        try {
            BitMatrix matrix = createBitMatrix(text);
            PixelImage image = matrixToImage(matrix);
            if (logo != null) {
                addLogo(image);
            }
            outputStream.write(PngCodec.encode(image));
        } catch (Exception e) {
            throw new IllegalArgumentException("生成二维码失败", e);
        }
    }

    /**
     * 生成二维码数据矩阵
     */
    private BitMatrix createBitMatrix(String text) throws WriterException {
        Map<EncodeHintType, Object> hints = new HashMap<>();
        hints.put(EncodeHintType.ERROR_CORRECTION, errorLevel);
        hints.put(EncodeHintType.CHARACTER_SET, charset);
        hints.put(EncodeHintType.MARGIN, margin);
        hints.put(EncodeHintType.DATA_MATRIX_COMPACT, true);
        if (this.hints != null) hints.putAll(this.hints);
        return new MultiFormatWriter().encode(text, format, width, height, hints);
    }

    /**
     * 矩阵转换为像素数据
     */
    private PixelImage matrixToImage(BitMatrix matrix) {
        int width = matrix.getWidth();
        int height = matrix.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            int offset = y * width;
            for (int x = 0; x < width; x++) {
                pixels[offset + x] = matrix.get(x, y) ? patternColor : backgroundColor;
            }
        }
        return new PixelImage(width, height, pixels);
    }

    /**
     * 添加logo到二维码（计算尺寸、居中、缩放合成、加边框），直接在二维码像素上合成
     */
    private void addLogo(PixelImage image) {
        PixelImage logoImage = ImageCodec.decode(logo);
        int qrWidth = image.width();
        int qrHeight = image.height();
        int logoWidth = (int) (qrWidth * logoScale);
        int logoHeight = (int) (qrHeight * logoScale);
        if (logoWidth <= 0 || logoHeight <= 0) return;
        double logoRatio = (double) logoImage.width() / logoImage.height();
        if (logoWidth / (double) logoHeight > logoRatio) {
            logoWidth = (int) (logoHeight * logoRatio);
        } else {
            logoHeight = (int) (logoWidth / logoRatio);
        }
        int x = (qrWidth - logoWidth) / 2;
        int y = (qrHeight - logoHeight) / 2;
        // image来自matrixToImage，为独占图像，可原地合成，避免整图复制
        int[] pixels = image.pixels();
        int[] logoPixels = logoImage.pixels();
        int logoSourceWidth = logoImage.width();
        int logoSourceHeight = logoImage.height();
        for (int dy = 0; dy < logoHeight; dy++) {
            int sy = dy * logoSourceHeight / logoHeight;
            int sourceRow = sy * logoSourceWidth;
            int targetRow = (y + dy) * qrWidth + x;
            for (int dx = 0; dx < logoWidth; dx++) {
                int sx = dx * logoSourceWidth / logoWidth;
                blendPixel(pixels, targetRow + dx, logoPixels[sourceRow + sx]);
            }
        }
        drawBorder(pixels, qrWidth, qrHeight, x, y, logoWidth, logoHeight, logoBorderColor);
    }

    /**
     * 按alpha将源像素合成到目标像素
     */
    private static void blendPixel(int[] pixels, int index, int source) {
        int alpha = source >>> 24;
        if (alpha == 255) {
            pixels[index] = source;
            return;
        }
        if (alpha == 0) return;
        int destination = pixels[index];
        int inverse = 255 - alpha;
        int red = (((source >> 16) & 0xFF) * alpha + ((destination >> 16) & 0xFF) * inverse) / 255;
        int green = (((source >> 8) & 0xFF) * alpha + ((destination >> 8) & 0xFF) * inverse) / 255;
        int blue = ((source & 0xFF) * alpha + (destination & 0xFF) * inverse) / 255;
        pixels[index] = 0xFF000000 | (red << 16) | (green << 8) | blue;
    }

    /**
     * 绘制2像素宽的矩形边框
     */
    private static void drawBorder(int[] pixels, int width, int height, int x, int y, int w, int h, int color) {
        for (int t = 0; t < 2; t++) {
            int left = x + t;
            int right = x + w - 1 - t;
            int top = y + t;
            int bottom = y + h - 1 - t;
            if (left > right || top > bottom) return;
            for (int i = Math.max(left, 0); i <= Math.min(right, width - 1); i++) {
                if (top >= 0 && top < height) blendPixel(pixels, top * width + i, color);
                if (bottom >= 0 && bottom < height) blendPixel(pixels, bottom * width + i, color);
            }
            for (int j = Math.max(top, 0); j <= Math.min(bottom, height - 1); j++) {
                if (left >= 0 && left < width) blendPixel(pixels, j * width + left, color);
                if (right >= 0 && right < width) blendPixel(pixels, j * width + right, color);
            }
        }
    }
}
