package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * PNG编解码实现，纯Java实现
 *
 * @author xiaochen
 */
@NullMarked
final class PngCodec {

    private static final byte[] SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private static final byte[] CHUNK_IDAT = {'I', 'D', 'A', 'T'};

    /**
     * Adam7隔行扫描的起始坐标与步长
     */
    private static final int[] PASS_X_START = {0, 4, 0, 2, 0, 1, 0};
    private static final int[] PASS_Y_START = {0, 0, 4, 0, 2, 0, 1};
    private static final int[] PASS_X_STEP = {8, 8, 4, 4, 2, 2, 1};
    private static final int[] PASS_Y_STEP = {8, 8, 8, 4, 4, 2, 2};

    private PngCodec() {
    }

    static boolean matches(byte[] data) {
        if (data.length < SIGNATURE.length) return false;
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (data[i] != SIGNATURE[i]) return false;
        }
        return true;
    }

    /**
     * 解码PNG图片
     *
     * @param data PNG文件字节
     * @return 像素数据
     */
    static PixelImage decode(byte[] data) {
        int pos = SIGNATURE.length;
        int width = 0;
        int height = 0;
        int bitDepth = 0;
        int colorType = 0;
        int interlace = 0;
        byte[] palette = null;
        byte[] transparency = null;
        int[] idatStarts = new int[8];
        int[] idatLengths = new int[8];
        int idatCount = 0;
        boolean ended = false;
        while (!ended && pos <= data.length - 12) {
            int length = readInt(data, pos);
            if (length < 0 || (long) pos + 12 + length > data.length) {
                throw new IllegalArgumentException("PNG数据损坏");
            }
            String type = new String(data, pos + 4, 4, StandardCharsets.US_ASCII);
            int start = pos + 8;
            switch (type) {
                case "IHDR" -> {
                    if (length < 13) throw new IllegalArgumentException("PNG头数据损坏");
                    width = readInt(data, start);
                    height = readInt(data, start + 4);
                    bitDepth = data[start + 8] & 0xFF;
                    colorType = data[start + 9] & 0xFF;
                    interlace = data[start + 12] & 0xFF;
                }
                case "PLTE" -> palette = Arrays.copyOfRange(data, start, start + length);
                case "tRNS" -> transparency = Arrays.copyOfRange(data, start, start + length);
                case "IDAT" -> {
                    if (idatCount == idatStarts.length) {
                        int grown = idatCount * 2;
                        idatStarts = Arrays.copyOf(idatStarts, grown);
                        idatLengths = Arrays.copyOf(idatLengths, grown);
                    }
                    idatStarts[idatCount] = start;
                    idatLengths[idatCount] = length;
                    idatCount++;
                }
                case "IEND" -> ended = true;
                default -> {
                    // 其余块与解码无关，直接跳过
                }
            }
            pos = start + length + 4;
        }
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("PNG缺少有效的IHDR数据");
        if (interlace != 0 && interlace != 1) throw new IllegalArgumentException("不支持的PNG隔行方式: " + interlace);
        int channels = switch (colorType) {
            case 0, 3 -> 1;
            case 2 -> 3;
            case 4 -> 2;
            case 6 -> 4;
            default -> throw new IllegalArgumentException("不支持的PNG颜色类型: " + colorType);
        };
        if (colorType == 3 && palette == null) throw new IllegalArgumentException("PNG缺少调色板数据");
        validateBitDepth(colorType, bitDepth);
        if ((long) width * height > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
        long expected = interlace == 0
                ? (long) (rowBytes(width, channels, bitDepth) + 1) * height
                : interlacedSize(width, height, channels, bitDepth);
        if (expected > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
        if (idatCount == 0) throw new IllegalArgumentException("PNG缺少图像数据");
        byte[] raw = inflate(data, idatStarts, idatLengths, idatCount, (int) expected);

        int[] argb = new int[width * height];
        int bitsPerPixel = channels * bitDepth;
        int bpp = Math.max(1, bitsPerPixel / 8);
        int offset = 0;
        int passCount = interlace == 0 ? 1 : 7;
        for (int pass = 0; pass < passCount; pass++) {
            int xStart = interlace == 0 ? 0 : PASS_X_START[pass];
            int yStart = interlace == 0 ? 0 : PASS_Y_START[pass];
            int xStep = interlace == 0 ? 1 : PASS_X_STEP[pass];
            int yStep = interlace == 0 ? 1 : PASS_Y_STEP[pass];
            int passWidth = width > xStart ? (width - xStart + xStep - 1) / xStep : 0;
            int passHeight = height > yStart ? (height - yStart + yStep - 1) / yStep : 0;
            if (passWidth == 0 || passHeight == 0) continue;
            int lineBytes = rowBytes(passWidth, channels, bitDepth);
            byte[] prev = new byte[lineBytes];
            byte[] cur = new byte[lineBytes];
            for (int row = 0; row < passHeight; row++) {
                int filter = raw[offset++] & 0xFF;
                System.arraycopy(raw, offset, cur, 0, lineBytes);
                offset += lineBytes;
                unfilter(filter, cur, prev, bpp);
                for (int col = 0; col < passWidth; col++) {
                    int x = xStart + col * xStep;
                    int y = yStart + row * yStep;
                    argb[y * width + x] = toArgb(cur, col, bitDepth, colorType, palette, transparency);
                }
                byte[] swap = prev;
                prev = cur;
                cur = swap;
            }
        }
        return new PixelImage(width, height, argb);
    }

    /**
     * 编码PNG图片，带透明通道时输出RGBA，否则输出RGB
     *
     * @param image   像素数据
     * @return PNG文件字节
     */
    static byte[] encode(PixelImage image) {
        int width = image.width();
        int height = image.height();
        int[] pixels = image.pixels();
        boolean alpha = false;
        for (int pixel : pixels) {
            if ((pixel >>> 24) != 0xFF) {
                alpha = true;
                break;
            }
        }
        int channels = alpha ? 4 : 3;
        long lineBytesLong = (long) width * channels;
        if (lineBytesLong > Integer.MAX_VALUE - 8 || (lineBytesLong + 1) * height > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("图片尺寸过大");
        }
        int lineBytes = (int) lineBytesLong;
        byte[] prev = new byte[lineBytes];
        byte[] cur = new byte[lineBytes];
        byte[] filtered = new byte[lineBytes];
        var rowDeflater = new RowDeflater(lineBytes, height);
        ByteArrayOutput compressed;
        try {
            for (int y = 0; y < height; y++) {
                int rowStart = y * width;
                for (int x = 0; x < width; x++) {
                    int pixel = pixels[rowStart + x];
                    if (alpha) {
                        int i = x * 4;
                        cur[i] = (byte) (pixel >> 16);
                        cur[i + 1] = (byte) (pixel >> 8);
                        cur[i + 2] = (byte) pixel;
                        cur[i + 3] = (byte) (pixel >> 24);
                    } else {
                        int i = x * 3;
                        cur[i] = (byte) (pixel >> 16);
                        cur[i + 1] = (byte) (pixel >> 8);
                        cur[i + 2] = (byte) pixel;
                    }
                }
                // Up过滤在照片/渐变类图片上接近最优，且免去多策略评估开销
                filterUp(cur, prev, filtered, lineBytes);
                rowDeflater.writeRow(filtered, lineBytes);
                byte[] swap = prev;
                prev = cur;
                cur = swap;
            }
            compressed = rowDeflater.finish();
        } finally {
            rowDeflater.close();
        }

        byte[] ihdr = new byte[13];
        writeInt(ihdr, 0, width);
        writeInt(ihdr, 4, height);
        ihdr[8] = 8;
        ihdr[9] = (byte) (alpha ? 6 : 2);
        var out = new ByteArrayOutputStream(compressed.length() + 64);
        out.write(SIGNATURE, 0, SIGNATURE.length);
        writeChunk(out, "IHDR", ihdr);
        writeIdatChunk(out, compressed);
        writeChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * 编码为调色板PNG（有损减色），仅适用于完全不透明的图片
     *
     * @param image     像素数据
     * @param maxColors 调色板最大颜色数
     * @return PNG文件字节
     */
    static byte[] encodeIndexed(PixelImage image, int maxColors) {
        int width = image.width();
        int height = image.height();
        var indexed = PaletteQuantizer.quantize(image.pixels(), maxColors);
        int[] palette = indexed.palette();
        byte[] indices = indexed.indices();
        int bitDepth = palette.length <= 2 ? 1 : palette.length <= 4 ? 2 : palette.length <= 16 ? 4 : 8;
        long lineBytesLong = ((long) width * bitDepth + 7) / 8;
        if (lineBytesLong > Integer.MAX_VALUE - 8 || (lineBytesLong + 1) * height > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("图片尺寸过大");
        }
        int lineBytes = (int) lineBytesLong;
        byte[] prev = new byte[lineBytes];
        byte[] cur = new byte[lineBytes];
        byte[] filtered = new byte[lineBytes];
        var rowDeflater = new RowDeflater(lineBytes, height);
        ByteArrayOutput compressed;
        try {
            for (int y = 0; y < height; y++) {
                Arrays.fill(cur, (byte) 0);
                for (int x = 0; x < width; x++) {
                    int value = indices[y * width + x] & 0xFF;
                    if (bitDepth == 8) {
                        cur[x] = (byte) value;
                    } else {
                        int bit = x * bitDepth;
                        cur[bit >> 3] |= (byte) (value << (8 - bitDepth - (bit & 7)));
                    }
                }
                filterUp(cur, prev, filtered, lineBytes);
                rowDeflater.writeRow(filtered, lineBytes);
                byte[] swap = prev;
                prev = cur;
                cur = swap;
            }
            compressed = rowDeflater.finish();
        } finally {
            rowDeflater.close();
        }
        byte[] ihdr = new byte[13];
        writeInt(ihdr, 0, width);
        writeInt(ihdr, 4, height);
        ihdr[8] = (byte) bitDepth;
        ihdr[9] = 3;
        byte[] plte = new byte[palette.length * 3];
        for (int i = 0; i < palette.length; i++) {
            plte[i * 3] = (byte) (palette[i] >> 16);
            plte[i * 3 + 1] = (byte) (palette[i] >> 8);
            plte[i * 3 + 2] = (byte) palette[i];
        }
        var out = new ByteArrayOutputStream(compressed.length() + plte.length + 64);
        out.write(SIGNATURE, 0, SIGNATURE.length);
        writeChunk(out, "IHDR", ihdr);
        writeChunk(out, "PLTE", plte);
        writeIdatChunk(out, compressed);
        writeChunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * 可访问内部缓冲区的字节数组输出流，写给chunk时避免toByteArray复制
     */
    private static final class ByteArrayOutput extends ByteArrayOutputStream {
        ByteArrayOutput(int size) {
            super(size);
        }

        byte[] buffer() {
            return buf;
        }

        int length() {
            return count;
        }
    }

    /**
     * 分块流式压缩：逐行写入过滤数据，按块嗂给Deflater，避免一次性分配整图raw
     */
    private static final class RowDeflater {
        private final Deflater deflater = new Deflater(4);
        private final ByteArrayOutput out;
        private final byte[] chunk;
        private final byte[] buffer = new byte[8192];
        private int chunkPos;

        RowDeflater(int lineBytes, int height) {
            int rowsPerChunk = Math.clamp((1 << 22) / (lineBytes + 1), 1, 64);
            this.chunk = new byte[rowsPerChunk * (lineBytes + 1)];
            this.out = new ByteArrayOutput(Math.clamp((long) lineBytes * height / 2, 256, 1 << 24));
        }

        void writeRow(byte[] filtered, int lineBytes) {
            if (chunkPos + lineBytes + 1 > chunk.length) flushChunk();
            chunk[chunkPos++] = 2;
            System.arraycopy(filtered, 0, chunk, chunkPos, lineBytes);
            chunkPos += lineBytes;
        }

        ByteArrayOutput finish() {
            flushChunk();
            deflater.finish();
            while (!deflater.finished()) {
                int count = deflater.deflate(buffer);
                if (count <= 0) break;
                out.write(buffer, 0, count);
            }
            return out;
        }

        void close() {
            deflater.end();
        }

        private void flushChunk() {
            if (chunkPos == 0) return;
            deflater.setInput(chunk, 0, chunkPos);
            while (!deflater.needsInput()) {
                int count = deflater.deflate(buffer);
                if (count <= 0) break;
                out.write(buffer, 0, count);
            }
            chunkPos = 0;
        }
    }

    private static void validateBitDepth(int colorType, int bitDepth) {
        boolean valid = switch (colorType) {
            case 0 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
            case 2, 4, 6 -> bitDepth == 8 || bitDepth == 16;
            case 3 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
            default -> false;
        };
        if (!valid) throw new IllegalArgumentException("不支持的PNG位深: " + bitDepth);
    }

    private static int rowBytes(int width, int channels, int bitDepth) {
        long bytes = ((long) width * channels * bitDepth + 7) / 8;
        if (bytes > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
        return (int) bytes;
    }

    private static long interlacedSize(int width, int height, int channels, int bitDepth) {
        long total = 0;
        for (int pass = 0; pass < 7; pass++) {
            int passWidth = width > PASS_X_START[pass]
                    ? (width - PASS_X_START[pass] + PASS_X_STEP[pass] - 1) / PASS_X_STEP[pass] : 0;
            int passHeight = height > PASS_Y_START[pass]
                    ? (height - PASS_Y_START[pass] + PASS_Y_STEP[pass] - 1) / PASS_Y_STEP[pass] : 0;
            if (passWidth == 0 || passHeight == 0) continue;
            total += (long) (rowBytes(passWidth, channels, bitDepth) + 1) * passHeight;
        }
        return total;
    }

    /**
     * 分段解压多个IDAT块，直接引用原数组避免拼接复制
     */
    private static byte[] inflate(byte[] data, int[] starts, int[] lengths, int count, int expected) {
        // Inflater在JDK 21未实现AutoCloseable，不能使用try-with-resources
        @SuppressWarnings("resource")
        var inflater = new Inflater();
        try {
            byte[] out = new byte[expected];
            int offset = 0;
            for (int i = 0; i < count && offset < expected; i++) {
                inflater.setInput(data, starts[i], lengths[i]);
                while (!inflater.needsInput() && offset < expected) {
                    int produced = inflater.inflate(out, offset, expected - offset);
                    if (produced == 0) break;
                    offset += produced;
                }
            }
            while (offset < expected) {
                int produced = inflater.inflate(out, offset, expected - offset);
                if (produced == 0) break;
                offset += produced;
            }
            if (offset != expected) throw new IllegalArgumentException("PNG图像数据不完整");
            return out;
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("PNG图像数据损坏", e);
        } finally {
            inflater.end();
        }
    }

    private static void unfilter(int filter, byte[] cur, byte[] prev, int bpp) {
        switch (filter) {
            case 0 -> {
            }
            case 1 -> {
                for (int i = bpp; i < cur.length; i++) {
                    cur[i] = (byte) (cur[i] + cur[i - bpp]);
                }
            }
            case 2 -> {
                for (int i = 0; i < cur.length; i++) {
                    cur[i] = (byte) (cur[i] + prev[i]);
                }
            }
            case 3 -> {
                for (int i = 0; i < cur.length; i++) {
                    int left = i >= bpp ? cur[i - bpp] & 0xFF : 0;
                    cur[i] = (byte) (cur[i] + ((left + (prev[i] & 0xFF)) >>> 1));
                }
            }
            case 4 -> {
                for (int i = 0; i < cur.length; i++) {
                    int a = i >= bpp ? cur[i - bpp] & 0xFF : 0;
                    int b = prev[i] & 0xFF;
                    int c = i >= bpp ? prev[i - bpp] & 0xFF : 0;
                    cur[i] = (byte) (cur[i] + paeth(a, b, c));
                }
            }
            default -> throw new IllegalArgumentException("不支持的PNG过滤类型: " + filter);
        }
    }

    private static int toArgb(byte[] row, int index, int bitDepth, int colorType,
                              byte @Nullable [] palette, byte @Nullable [] transparency) {
        return switch (colorType) {
            case 0 -> {
                int value = sample(row, index, bitDepth);
                int gray = to8(value, bitDepth);
                int alpha = 255;
                if (transparency != null && transparency.length >= 2) {
                    int key = ((transparency[0] & 0xFF) << 8) | (transparency[1] & 0xFF);
                    if (value == key) alpha = 0;
                }
                yield (alpha << 24) | (gray << 16) | (gray << 8) | gray;
            }
            case 2 -> {
                int red = sample(row, index * 3, bitDepth);
                int green = sample(row, index * 3 + 1, bitDepth);
                int blue = sample(row, index * 3 + 2, bitDepth);
                int alpha = 255;
                if (transparency != null && transparency.length >= 6) {
                    int keyRed = ((transparency[0] & 0xFF) << 8) | (transparency[1] & 0xFF);
                    int keyGreen = ((transparency[2] & 0xFF) << 8) | (transparency[3] & 0xFF);
                    int keyBlue = ((transparency[4] & 0xFF) << 8) | (transparency[5] & 0xFF);
                    if (red == keyRed && green == keyGreen && blue == keyBlue) alpha = 0;
                }
                yield (alpha << 24) | (to8(red, bitDepth) << 16) | (to8(green, bitDepth) << 8) | to8(blue, bitDepth);
            }
            case 3 -> {
                int i = sample(row, index, bitDepth);
                if (palette == null || i * 3 + 2 >= palette.length) {
                    throw new IllegalArgumentException("PNG调色板数据损坏");
                }
                int alpha = transparency != null && i < transparency.length ? transparency[i] & 0xFF : 255;
                yield (alpha << 24)
                        | ((palette[i * 3] & 0xFF) << 16)
                        | ((palette[i * 3 + 1] & 0xFF) << 8)
                        | (palette[i * 3 + 2] & 0xFF);
            }
            case 4 -> {
                int gray = to8(sample(row, index * 2, bitDepth), bitDepth);
                int alpha = to8(sample(row, index * 2 + 1, bitDepth), bitDepth);
                yield (alpha << 24) | (gray << 16) | (gray << 8) | gray;
            }
            case 6 -> {
                int red = to8(sample(row, index * 4, bitDepth), bitDepth);
                int green = to8(sample(row, index * 4 + 1, bitDepth), bitDepth);
                int blue = to8(sample(row, index * 4 + 2, bitDepth), bitDepth);
                int alpha = to8(sample(row, index * 4 + 3, bitDepth), bitDepth);
                yield (alpha << 24) | (red << 16) | (green << 8) | blue;
            }
            default -> throw new IllegalArgumentException("不支持的PNG颜色类型: " + colorType);
        };
    }

    private static int sample(byte[] row, int index, int bitDepth) {
        return switch (bitDepth) {
            case 8 -> row[index] & 0xFF;
            case 16 -> ((row[index * 2] & 0xFF) << 8) | (row[index * 2 + 1] & 0xFF);
            default -> {
                int bit = index * bitDepth;
                int value = row[bit >> 3] & 0xFF;
                int shift = 8 - bitDepth - (bit & 7);
                yield (value >> shift) & ((1 << bitDepth) - 1);
            }
        };
    }

    private static int to8(int value, int bitDepth) {
        if (bitDepth == 8) return value;
        if (bitDepth == 16) return value >> 8;
        return value * 255 / ((1 << bitDepth) - 1);
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) return a;
        if (pb <= pc) return b;
        return c;
    }

    /**
     * Up过滤：当前行减去上一行
     */
    private static void filterUp(byte[] cur, byte[] prev, byte[] out, int length) {
        for (int i = 0; i < length; i++) {
            out[i] = (byte) (cur[i] - prev[i]);
        }
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) {
        writeInt(out, data.length);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        out.write(typeBytes, 0, 4);
        out.write(data, 0, data.length);
        var crc = new CRC32();
        crc.update(typeBytes, 0, 4);
        crc.update(data, 0, data.length);
        writeInt(out, (int) crc.getValue());
    }

    private static void writeIdatChunk(ByteArrayOutputStream out, ByteArrayOutput data) {
        int length = data.length();
        byte[] buffer = data.buffer();
        writeInt(out, length);
        out.write(CHUNK_IDAT, 0, 4);
        out.write(buffer, 0, length);
        var crc = new CRC32();
        crc.update(CHUNK_IDAT, 0, 4);
        crc.update(buffer, 0, length);
        writeInt(out, (int) crc.getValue());
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    private static void writeInt(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }
}
