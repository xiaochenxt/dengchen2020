package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;

import java.io.ByteArrayOutputStream;

import static io.github.dengchen2020.core.utils.image.JpegConstants.AC_CHROMINANCE_BITS;
import static io.github.dengchen2020.core.utils.image.JpegConstants.AC_CHROMINANCE_VALUES;
import static io.github.dengchen2020.core.utils.image.JpegConstants.AC_LUMINANCE_BITS;
import static io.github.dengchen2020.core.utils.image.JpegConstants.AC_LUMINANCE_VALUES;
import static io.github.dengchen2020.core.utils.image.JpegConstants.CHROMINANCE_QUANT;
import static io.github.dengchen2020.core.utils.image.JpegConstants.DC_CHROMINANCE_BITS;
import static io.github.dengchen2020.core.utils.image.JpegConstants.DC_CHROMINANCE_VALUES;
import static io.github.dengchen2020.core.utils.image.JpegConstants.DC_LUMINANCE_BITS;
import static io.github.dengchen2020.core.utils.image.JpegConstants.DC_LUMINANCE_VALUES;
import static io.github.dengchen2020.core.utils.image.JpegConstants.LUMINANCE_QUANT;
import static io.github.dengchen2020.core.utils.image.JpegConstants.ZIGZAG;

/**
 * JPEG编码实现，输出YCbCr 4:2:0的标准Huffman编码JPEG，纯Java实现
 *
 * @author xiaochen
 */
@NullMarked
final class JpegEncoder {

    /**
     * AAN正向DCT的缩放因子
     */
    private static final double[] AASF = {
            1.0, 1.387039845, 1.306562965, 1.175875602, 1.0, 0.785694958, 0.541196100, 0.275899379
    };
    private static final HuffmanEncoder DC_LUMINANCE;
    private static final HuffmanEncoder AC_LUMINANCE;
    private static final HuffmanEncoder DC_CHROMINANCE;
    private static final HuffmanEncoder AC_CHROMINANCE;

    static {
        DC_LUMINANCE = HuffmanEncoder.of(DC_LUMINANCE_BITS, DC_LUMINANCE_VALUES);
        AC_LUMINANCE = HuffmanEncoder.of(AC_LUMINANCE_BITS, AC_LUMINANCE_VALUES);
        DC_CHROMINANCE = HuffmanEncoder.of(DC_CHROMINANCE_BITS, DC_CHROMINANCE_VALUES);
        AC_CHROMINANCE = HuffmanEncoder.of(AC_CHROMINANCE_BITS, AC_CHROMINANCE_VALUES);
    }

    private JpegEncoder() {
    }

    /**
     * 编码JPEG图片
     *
     * @param image   像素数据
     * @param quality 压缩质量，0到1，值越大画质越好
     * @return JPEG文件字节
     */
    static byte[] encode(PixelImage image, float quality) {
        int width = image.width();
        int height = image.height();
        int[] pixels = image.pixels();
        int[] luminanceQuant = scaleQuant(LUMINANCE_QUANT, quality);
        int[] chrominanceQuant = scaleQuant(CHROMINANCE_QUANT, quality);
        double[] luminanceScale = quantScale(luminanceQuant);
        double[] chrominanceScale = quantScale(chrominanceQuant);

        int initialCapacity = Math.clamp((long) width * height / 4, 1024, Integer.MAX_VALUE - 8);
        var out = new ByteArrayOutputStream(initialCapacity);
        writeMarker(out, 0xD8);
        writeApp0(out);
        writeQuantTable(out, 0, luminanceQuant);
        writeQuantTable(out, 1, chrominanceQuant);
        writeFrameHeader(out, width, height);
        writeHuffmanTable(out, 0x00, DC_LUMINANCE_BITS, DC_LUMINANCE_VALUES);
        writeHuffmanTable(out, 0x10, AC_LUMINANCE_BITS, AC_LUMINANCE_VALUES);
        writeHuffmanTable(out, 0x01, DC_CHROMINANCE_BITS, DC_CHROMINANCE_VALUES);
        writeHuffmanTable(out, 0x11, AC_CHROMINANCE_BITS, AC_CHROMINANCE_VALUES);
        writeScanHeader(out);

        var writer = new BitWriter(out);
        int mcuCols = (width + 15) / 16;
        int mcuRows = (height + 15) / 16;
        int[] previousDc = new int[3];
        int[] level = new int[64];
        int[] block = new int[64];
        double[] workspace = new double[64];
        for (int my = 0; my < mcuRows; my++) {
            for (int mx = 0; mx < mcuCols; mx++) {
                for (int by = 0; by < 2; by++) {
                    for (int bx = 0; bx < 2; bx++) {
                        fillLuminance(pixels, width, height, mx * 16 + bx * 8, my * 16 + by * 8, level);
                        transform(level, block, workspace, luminanceScale);
                        encodeBlock(writer, block, DC_LUMINANCE, AC_LUMINANCE, previousDc, 0);
                    }
                }
                fillChrominance(pixels, width, height, mx * 16, my * 16, level, true);
                transform(level, block, workspace, chrominanceScale);
                encodeBlock(writer, block, DC_CHROMINANCE, AC_CHROMINANCE, previousDc, 1);
                fillChrominance(pixels, width, height, mx * 16, my * 16, level, false);
                transform(level, block, workspace, chrominanceScale);
                encodeBlock(writer, block, DC_CHROMINANCE, AC_CHROMINANCE, previousDc, 2);
            }
        }
        writer.flush();
        writeMarker(out, 0xD9);
        return out.toByteArray();
    }

    private static void fillLuminance(int[] pixels, int width, int height, int x0, int y0, int[] level) {
        for (int y = 0; y < 8; y++) {
            int py = Math.min(y0 + y, height - 1);
            for (int x = 0; x < 8; x++) {
                int px = Math.min(x0 + x, width - 1);
                int rgb = pixels[py * width + px];
                int red = (rgb >> 16) & 0xFF;
                int green = (rgb >> 8) & 0xFF;
                int blue = rgb & 0xFF;
                level[y * 8 + x] = ((77 * red + 150 * green + 29 * blue) >> 8) - 128;
            }
        }
    }

    private static void fillChrominance(int[] pixels, int width, int height, int x0, int y0, int[] level, boolean blue) {
        for (int y = 0; y < 8; y++) {
            int py0 = Math.min(y0 + y * 2, height - 1);
            int py1 = Math.min(y0 + y * 2 + 1, height - 1);
            for (int x = 0; x < 8; x++) {
                int px0 = Math.min(x0 + x * 2, width - 1);
                int px1 = Math.min(x0 + x * 2 + 1, width - 1);
                int sum = chrominance(pixels[py0 * width + px0], blue)
                        + chrominance(pixels[py0 * width + px1], blue)
                        + chrominance(pixels[py1 * width + px0], blue)
                        + chrominance(pixels[py1 * width + px1], blue);
                level[y * 8 + x] = sum / 4 - 128;
            }
        }
    }

    private static int chrominance(int rgb, boolean blue) {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blueValue = rgb & 0xFF;
        if (blue) {
            return ((-43 * red - 85 * green + 128 * blueValue) >> 8) + 128;
        }
        return ((128 * red - 107 * green - 21 * blueValue) >> 8) + 128;
    }

    /**
     * AAN快速正向DCT并按量化缩放表量化，输出自然顺序的量化系数
     */
    private static void transform(int[] level, int[] block, double[] workspace, double[] quantScale) {
        for (int i = 0; i < 8; i++) {
            int offset = i * 8;
            double d0 = level[offset];
            double d1 = level[offset + 1];
            double d2 = level[offset + 2];
            double d3 = level[offset + 3];
            double d4 = level[offset + 4];
            double d5 = level[offset + 5];
            double d6 = level[offset + 6];
            double d7 = level[offset + 7];
            double tmp0 = d0 + d7;
            double tmp7 = d0 - d7;
            double tmp1 = d1 + d6;
            double tmp6 = d1 - d6;
            double tmp2 = d2 + d5;
            double tmp5 = d2 - d5;
            double tmp3 = d3 + d4;
            double tmp4 = d3 - d4;
            double tmp10 = tmp0 + tmp3;
            double tmp13 = tmp0 - tmp3;
            double tmp11 = tmp1 + tmp2;
            double tmp12 = tmp1 - tmp2;
            workspace[offset] = tmp10 + tmp11;
            workspace[offset + 4] = tmp10 - tmp11;
            double z1 = (tmp12 + tmp13) * 0.707106781;
            workspace[offset + 2] = tmp13 + z1;
            workspace[offset + 6] = tmp13 - z1;
            tmp10 = tmp4 + tmp5;
            tmp11 = tmp5 + tmp6;
            tmp12 = tmp6 + tmp7;
            double z5 = (tmp10 - tmp12) * 0.382683433;
            double z2 = 0.541196100 * tmp10 + z5;
            double z4 = 1.306562965 * tmp12 + z5;
            double z3 = tmp11 * 0.707106781;
            double z11 = tmp7 + z3;
            double z13 = tmp7 - z3;
            workspace[offset + 5] = z13 + z2;
            workspace[offset + 3] = z13 - z2;
            workspace[offset + 1] = z11 + z4;
            workspace[offset + 7] = z11 - z4;
        }
        for (int i = 0; i < 8; i++) {
            double d0 = workspace[i];
            double d1 = workspace[i + 8];
            double d2 = workspace[i + 16];
            double d3 = workspace[i + 24];
            double d4 = workspace[i + 32];
            double d5 = workspace[i + 40];
            double d6 = workspace[i + 48];
            double d7 = workspace[i + 56];
            double tmp0 = d0 + d7;
            double tmp7 = d0 - d7;
            double tmp1 = d1 + d6;
            double tmp6 = d1 - d6;
            double tmp2 = d2 + d5;
            double tmp5 = d2 - d5;
            double tmp3 = d3 + d4;
            double tmp4 = d3 - d4;
            double tmp10 = tmp0 + tmp3;
            double tmp13 = tmp0 - tmp3;
            double tmp11 = tmp1 + tmp2;
            double tmp12 = tmp1 - tmp2;
            workspace[i] = tmp10 + tmp11;
            workspace[i + 32] = tmp10 - tmp11;
            double z1 = (tmp12 + tmp13) * 0.707106781;
            workspace[i + 16] = tmp13 + z1;
            workspace[i + 48] = tmp13 - z1;
            tmp10 = tmp4 + tmp5;
            tmp11 = tmp5 + tmp6;
            tmp12 = tmp6 + tmp7;
            double z5 = (tmp10 - tmp12) * 0.382683433;
            double z2 = 0.541196100 * tmp10 + z5;
            double z4 = 1.306562965 * tmp12 + z5;
            double z3 = tmp11 * 0.707106781;
            double z11 = tmp7 + z3;
            double z13 = tmp7 - z3;
            workspace[i + 40] = z13 + z2;
            workspace[i + 24] = z13 - z2;
            workspace[i + 8] = z11 + z4;
            workspace[i + 56] = z11 - z4;
        }
        for (int i = 0; i < 64; i++) {
            int value = (int) Math.round(workspace[i] * quantScale[i]);
            // 标准霍夫曼表只覆盖到幅值1023，超出必须钳制，否则会写出0位码破坏位流
            block[i] = Math.clamp(value, -1023, 1023);
        }
    }

    private static double[] quantScale(int[] quant) {
        double[] scale = new double[64];
        for (int i = 0; i < 64; i++) {
            scale[i] = 1.0 / (quant[i] * AASF[i & 7] * AASF[i >> 3] * 8);
        }
        return scale;
    }

    private static void encodeBlock(BitWriter writer, int[] block, HuffmanEncoder dcTable, HuffmanEncoder acTable,
                                    int[] previousDc, int index) {
        int difference = block[0] - previousDc[index];
        previousDc[index] = block[0];
        int category = bitLength(difference);
        writer.write(dcTable.codes[category], dcTable.lengths[category]);
        if (category > 0) {
            // 负数的幅值位取 one's complement，即写入value - 1的低位，否则解码端会偏移1
            writer.write(difference < 0 ? difference - 1 : difference, category);
        }
        int run = 0;
        for (int k = 1; k < 64; k++) {
            int value = block[ZIGZAG[k]];
            if (value == 0) {
                run++;
                continue;
            }
            while (run >= 16) {
                writer.write(acTable.codes[0xF0], acTable.lengths[0xF0]);
                run -= 16;
            }
            int size = bitLength(value);
            int symbol = (run << 4) | size;
            writer.write(acTable.codes[symbol], acTable.lengths[symbol]);
            writer.write(value < 0 ? value - 1 : value, size);
            run = 0;
        }
        if (run > 0) {
            writer.write(acTable.codes[0x00], acTable.lengths[0x00]);
        }
    }

    private static int bitLength(int value) {
        int abs = Math.abs(value);
        int length = 0;
        while (abs > 0) {
            length++;
            abs >>= 1;
        }
        return length;
    }

    private static int[] scaleQuant(int[] base, float quality) {
        int value = Math.clamp(Math.round(quality * 100), 1, 100);
        int scale = value < 50 ? 5000 / value : 200 - value * 2;
        int[] table = new int[64];
        for (int i = 0; i < 64; i++) {
            int quant = (base[i] * scale + 50) / 100;
            table[i] = Math.clamp(quant, 1, 255);
        }
        return table;
    }

    private static void writeApp0(ByteArrayOutputStream out) {
        writeMarker(out, 0xE0);
        writeShort(out, 16);
        out.write('J');
        out.write('F');
        out.write('I');
        out.write('F');
        out.write(0);
        out.write(1);
        out.write(1);
        out.write(0);
        writeShort(out, 1);
        writeShort(out, 1);
        out.write(0);
        out.write(0);
    }

    private static void writeQuantTable(ByteArrayOutputStream out, int index, int[] quant) {
        writeMarker(out, 0xDB);
        writeShort(out, 67);
        out.write(index);
        for (int i = 0; i < 64; i++) {
            out.write(quant[ZIGZAG[i]]);
        }
    }

    private static void writeFrameHeader(ByteArrayOutputStream out, int width, int height) {
        writeMarker(out, 0xC0);
        writeShort(out, 17);
        out.write(8);
        writeShort(out, height);
        writeShort(out, width);
        out.write(3);
        out.write(1);
        out.write(0x22);
        out.write(0);
        out.write(2);
        out.write(0x11);
        out.write(1);
        out.write(3);
        out.write(0x11);
        out.write(1);
    }

    private static void writeHuffmanTable(ByteArrayOutputStream out, int classAndIndex, int[] bits, int[] values) {
        writeMarker(out, 0xC4);
        writeShort(out, 2 + 1 + 16 + values.length);
        out.write(classAndIndex);
        for (int length = 1; length <= 16; length++) {
            out.write(bits[length]);
        }
        for (int value : values) {
            out.write(value);
        }
    }

    private static void writeScanHeader(ByteArrayOutputStream out) {
        writeMarker(out, 0xDA);
        writeShort(out, 12);
        out.write(3);
        out.write(1);
        out.write(0x00);
        out.write(2);
        out.write(0x11);
        out.write(3);
        out.write(0x11);
        out.write(0);
        out.write(63);
        out.write(0);
    }

    private static void writeMarker(ByteArrayOutputStream out, int marker) {
        out.write(0xFF);
        out.write(marker);
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write((value >> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    /**
     * 编码端霍夫曼码表
     */
    private record HuffmanEncoder(int[] codes, int[] lengths) {

        static HuffmanEncoder of(int[] bits, int[] values) {
            int[] codes = new int[256];
            int[] lengths = new int[256];
            int code = 0;
            int index = 0;
            for (int length = 1; length <= 16; length++) {
                for (int i = 0; i < bits[length]; i++) {
                    int value = values[index++];
                    codes[value] = code;
                    lengths[value] = length;
                    code++;
                }
                code <<= 1;
            }
            return new HuffmanEncoder(codes, lengths);
        }
    }

    /**
     * 熵编码字节写入器，自动处理0xFF字节填充
     */
    private static final class BitWriter {
        private final ByteArrayOutputStream out;
        private long buffer;
        private int bitCount;

        BitWriter(ByteArrayOutputStream out) {
            this.out = out;
        }

        void write(int code, int length) {
            buffer = (buffer << length) | (code & ((1L << length) - 1));
            bitCount += length;
            while (bitCount >= 8) {
                int value = (int) ((buffer >>> (bitCount - 8)) & 0xFF);
                out.write(value);
                if (value == 0xFF) out.write(0x00);
                bitCount -= 8;
            }
        }

        void flush() {
            if (bitCount > 0) {
                int value = (int) ((buffer << (8 - bitCount)) & 0xFF) | (0xFF >>> bitCount);
                out.write(value);
                if (value == 0xFF) out.write(0x00);
                bitCount = 0;
            }
        }
    }
}
