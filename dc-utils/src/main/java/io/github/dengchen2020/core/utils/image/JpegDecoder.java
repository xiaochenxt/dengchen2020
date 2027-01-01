package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

import static io.github.dengchen2020.core.utils.image.JpegConstants.ZIGZAG;

/**
 * JPEG解码实现，支持baseline、扩展顺序与渐进式JPEG，纯Java实现
 *
 * @author xiaochen
 */
@NullMarked
final class JpegDecoder {

    /**
     * AAN快速IDCT的定点常量，缩放因子为4096
     */
    private static final int FIX_0_541196100 = f2f(0.5411961f);
    private static final int FIX_N_1_847759065 = f2f(-1.847759065f);
    private static final int FIX_0_765366865 = f2f(0.765366865f);
    private static final int FIX_1_175875602 = f2f(1.175875602f);
    private static final int FIX_0_298631336 = f2f(0.298631336f);
    private static final int FIX_2_053119869 = f2f(2.053119869f);
    private static final int FIX_3_072711026 = f2f(3.072711026f);
    private static final int FIX_1_501321110 = f2f(1.501321110f);
    private static final int FIX_N_0_899976223 = f2f(-0.899976223f);
    private static final int FIX_N_2_562915447 = f2f(-2.562915447f);
    private static final int FIX_N_1_961570560 = f2f(-1.961570560f);
    private static final int FIX_N_0_390180644 = f2f(-0.390180644f);

    private static int f2f(float value) {
        return (int) (value * 4096 + 0.5f);
    }

    private JpegDecoder() {
    }

    static boolean matches(byte[] data) {
        return data.length > 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
    }

    /**
     * 解码JPEG图片
     *
     * @param data JPEG文件字节
     * @return 像素数据
     */
    static PixelImage decode(byte[] data) {
        int[][] quantTables = new int[4][];
        HuffmanTable[] dcTables = new HuffmanTable[4];
        HuffmanTable[] acTables = new HuffmanTable[4];
        Frame frame = null;
        int restartInterval = 0;
        int adobeTransform = -1;
        int pos = 2;
        while (pos < data.length) {
            while (pos < data.length && (data[pos] & 0xFF) != 0xFF) pos++;
            while (pos < data.length && (data[pos] & 0xFF) == 0xFF) pos++;
            if (pos >= data.length) break;
            int marker = data[pos++] & 0xFF;
            switch (marker) {
                case 0x01, 0xD0, 0xD1, 0xD2, 0xD3, 0xD4, 0xD5, 0xD6, 0xD7 -> {
                    // 无长度字段的标记
                }
                case 0xD8 -> {
                    // SOI
                }
                case 0xD9 -> pos = data.length;
                case 0xDB -> pos = readQuantTables(data, pos, quantTables);
                case 0xC4 -> pos = readHuffmanTables(data, pos, dcTables, acTables);
                case 0xDD -> {
                    int length = segmentLength(data, pos);
                    restartInterval = readShort(data, pos + 2);
                    pos += length;
                }
                case 0xEE -> {
                    int length = segmentLength(data, pos);
                    if (length >= 14 && matchesAdobe(data, pos + 2)) {
                        adobeTransform = data[pos + 13] & 0xFF;
                    }
                    pos += length;
                }
                case 0xC0, 0xC1, 0xC2 -> {
                    frame = readFrame(data, pos, marker == 0xC2);
                    pos += segmentLength(data, pos);
                }
                case 0xDA -> {
                    if (frame == null) throw new IllegalArgumentException("JPEG缺少帧头");
                    int length = segmentLength(data, pos);
                    if (length < 6) throw new IllegalArgumentException("JPEG扫描头数据损坏");
                    int scanStart = pos + length;
                    ScanInfo[] scan = readScanHeader(data, pos, frame);
                    int ss = data[pos + length - 3] & 0xFF;
                    int se = data[pos + length - 2] & 0xFF;
                    int ah = (data[pos + length - 1] >> 4) & 0x0F;
                    int al = data[pos + length - 1] & 0x0F;
                    var reader = new BitReader(data, scanStart);
                    decodeScan(reader, frame, scan, ss, se, ah, al, restartInterval, quantTables, dcTables, acTables);
                    pos = Math.max(reader.position(), scanStart);
                }
                default -> {
                    if (marker >= 0xC0 && marker <= 0xCF) {
                        throw new IllegalArgumentException("不支持的JPEG编码方式: 0x" + Integer.toHexString(marker));
                    }
                    pos += segmentLength(data, pos);
                }
            }
        }
        if (frame == null) throw new IllegalArgumentException("JPEG缺少帧头");
        if (frame.progressive()) {
            for (Component component : frame.components()) {
                int[] quant = Objects.requireNonNull(quantTables[component.quantTableIndex], "JPEG缺少量化表");
                finishComponent(component, quant);
            }
        }
        return toImage(frame, adobeTransform);
    }

    private static int segmentLength(byte[] data, int pos) {
        int length = readShort(data, pos);
        if (length < 2 || (long) pos + length > data.length) {
            throw new IllegalArgumentException("JPEG段数据损坏");
        }
        return length;
    }

    private static int readQuantTables(byte[] data, int pos, int[][] quantTables) {
        int length = segmentLength(data, pos);
        int end = pos + length;
        int p = pos + 2;
        while (p < end) {
            int precision = (data[p] >> 4) & 0x0F;
            int index = data[p] & 0x0F;
            p++;
            if (index > 3) throw new IllegalArgumentException("JPEG量化表编号非法");
            int needed = precision == 0 ? 64 : 128;
            if (p + needed > end) throw new IllegalArgumentException("JPEG量化表数据损坏");
            int[] table = new int[64];
            for (int i = 0; i < 64; i++) {
                table[ZIGZAG[i]] = precision == 0 ? data[p + i] & 0xFF : readShort(data, p + i * 2);
            }
            p += needed;
            quantTables[index] = table;
        }
        return end;
    }

    private static int readHuffmanTables(byte[] data, int pos, HuffmanTable[] dcTables, HuffmanTable[] acTables) {
        int length = segmentLength(data, pos);
        int end = pos + length;
        int p = pos + 2;
        while (p < end) {
            int tableClass = (data[p] >> 4) & 0x0F;
            int index = data[p] & 0x0F;
            p++;
            if (index > 3) throw new IllegalArgumentException("JPEG霍夫曼表编号非法");
            if (p + 16 > end) throw new IllegalArgumentException("JPEG霍夫曼表数据损坏");
            int[] bits = new int[17];
            int count = 0;
            for (int i = 1; i <= 16; i++) {
                bits[i] = data[p++] & 0xFF;
                count += bits[i];
            }
            if (p + count > end) throw new IllegalArgumentException("JPEG霍夫曼表数据损坏");
            int[] values = new int[count];
            for (int i = 0; i < count; i++) {
                values[i] = data[p++] & 0xFF;
            }
            var table = new HuffmanTable(bits, values);
            if (tableClass == 0) {
                dcTables[index] = table;
            } else {
                acTables[index] = table;
            }
        }
        return end;
    }

    private static Frame readFrame(byte[] data, int pos, boolean progressive) {
        int length = segmentLength(data, pos);
        int start = pos + 2;
        int precision = data[start] & 0xFF;
        if (precision != 8) throw new IllegalArgumentException("仅支持8位精度的JPEG");
        int height = readShort(data, start + 1);
        int width = readShort(data, start + 3);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("JPEG宽高不可为0");
        if ((long) width * height > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
        int count = data[start + 5] & 0xFF;
        if (count != 1 && count != 3) throw new IllegalArgumentException("仅支持灰度或YCbCr的JPEG");
        if (length < 8 + count * 3) throw new IllegalArgumentException("JPEG帧头数据损坏");
        var components = new Component[count];
        int maxH = 1;
        int maxV = 1;
        for (int i = 0; i < count; i++) {
            int offset = start + 6 + i * 3;
            int id = data[offset] & 0xFF;
            int sampling = data[offset + 1] & 0xFF;
            int h = (sampling >> 4) & 0x0F;
            int v = sampling & 0x0F;
            if (h < 1 || h > 4 || v < 1 || v > 4) throw new IllegalArgumentException("JPEG采样因子非法");
            components[i] = new Component(id, h, v, data[offset + 2] & 0xFF);
            maxH = Math.max(maxH, h);
            maxV = Math.max(maxV, v);
        }
        int mcuCols = (width + 8 * maxH - 1) / (8 * maxH);
        int mcuRows = (height + 8 * maxV - 1) / (8 * maxV);
        for (Component component : components) {
            component.blocksPerLine = mcuCols * component.h;
            component.blocksPerColumn = mcuRows * component.v;
            // 非隔行扫描按实际图像范围计算块数，不含MCU填充块
            component.scanBlocksPerLine = (width * component.h + 8 * maxH - 1) / (8 * maxH);
            component.scanBlocksPerColumn = (height * component.v + 8 * maxV - 1) / (8 * maxV);
            component.planeWidth = component.blocksPerLine * 8;
            component.planeHeight = component.blocksPerColumn * 8;
            long planeSize = (long) component.planeWidth * component.planeHeight;
            if (planeSize > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
            component.plane = new byte[(int) planeSize];
            if (progressive) {
                long coefficientCount = (long) component.blocksPerLine * component.blocksPerColumn * 64;
                if (coefficientCount > Integer.MAX_VALUE - 8) throw new IllegalArgumentException("图片尺寸过大");
                component.coefficients = new short[(int) coefficientCount];
            }
        }
        return new Frame(width, height, components, maxH, maxV, mcuCols, mcuRows, progressive);
    }

    private static ScanInfo[] readScanHeader(byte[] data, int pos, Frame frame) {
        int length = readShort(data, pos);
        int p = pos + 2;
        int count = data[p++] & 0xFF;
        if (count == 0) throw new IllegalArgumentException("JPEG扫描头数据损坏");
        if (length < 6 + count * 2) throw new IllegalArgumentException("JPEG扫描头数据损坏");
        var scan = new ScanInfo[count];
        for (int i = 0; i < count; i++) {
            int id = data[p++] & 0xFF;
            int tables = data[p++] & 0xFF;
            Component component = frame.findComponent(id);
            if (component == null) throw new IllegalArgumentException("JPEG扫描头引用了不存在的分量");
            scan[i] = new ScanInfo(component, (tables >> 4) & 0x0F, tables & 0x0F);
        }
        return scan;
    }

    private static void decodeScan(BitReader reader, Frame frame, ScanInfo[] scan, int ss, int se, int ah, int al,
                                  int restartInterval, int[][] quantTables, HuffmanTable[] dcTables, HuffmanTable[] acTables) {
        var state = new ScanState(frame, quantTables, dcTables, acTables, scan.length, ss, se, ah, al);
        int[] workspace = new int[64];
        int[] idctWorkspace = new int[64];
        if (scan.length > 1) {
            int mcu = 0;
            for (int my = 0; my < frame.mcuRows(); my++) {
                for (int mx = 0; mx < frame.mcuCols(); mx++) {
                    if (restartInterval > 0 && mcu > 0 && mcu % restartInterval == 0) {
                        reader.restart();
                        Arrays.fill(state.predictors, 0);
                        state.eobRun = 0;
                    }
                    for (int i = 0; i < scan.length; i++) {
                        Component component = scan[i].component;
                        for (int v = 0; v < component.v; v++) {
                            for (int h = 0; h < component.h; h++) {
                                decodeBlock(reader, state, scan[i], mx * component.h + h, my * component.v + v,
                                        i, workspace, idctWorkspace);
                            }
                        }
                    }
                    mcu++;
                }
            }
        } else {
            ScanInfo info = scan[0];
            Component component = info.component;
            int total = component.scanBlocksPerLine * component.scanBlocksPerColumn;
            for (int index = 0; index < total; index++) {
                if (restartInterval > 0 && index > 0 && index % restartInterval == 0) {
                    reader.restart();
                    state.predictors[0] = 0;
                    state.eobRun = 0;
                }
                decodeBlock(reader, state, info, index % component.scanBlocksPerLine,
                        index / component.scanBlocksPerLine, 0, workspace, idctWorkspace);
            }
        }
    }

    private static void decodeBlock(BitReader reader, ScanState state, ScanInfo info, int blockX, int blockY,
                                    int scanIndex, int[] workspace, int[] idctWorkspace) {
        Component component = info.component;
        int[] quant = Objects.requireNonNull(state.quantTables[component.quantTableIndex], "JPEG缺少量化表");
        if (!state.frame.progressive()) {
            decodeSequentialBlock(reader, state, info, component, blockX, blockY, scanIndex, quant, workspace, idctWorkspace);
            return;
        }
        int base = (blockY * component.blocksPerLine + blockX) * 64;
        short[] coefficients = component.coefficients;
        if (state.ss == 0) {
            if (state.ah == 0) {
                HuffmanTable dc = Objects.requireNonNull(state.dcTables[info.dcTableIndex], "JPEG缺少霍夫曼表");
                int category = dc.decode(reader);
                state.predictors[scanIndex] += reader.receiveExtend(category);
                coefficients[base] = (short) (state.predictors[scanIndex] << state.al);
            } else if (reader.readBit() != 0) {
                coefficients[base] |= (short) (1 << state.al);
            }
            return;
        }
        HuffmanTable ac = Objects.requireNonNull(state.acTables[info.acTableIndex], "JPEG缺少霍夫曼表");
        if (state.ah == 0) {
            decodeAcFirst(reader, state, ac, coefficients, base);
        } else {
            decodeAcRefine(reader, state, ac, coefficients, base);
        }
    }

    private static void decodeSequentialBlock(BitReader reader, ScanState state, ScanInfo info, Component component,
                                              int blockX, int blockY, int scanIndex, int[] quant,
                                              int[] workspace, int[] idctWorkspace) {
        HuffmanTable dc = Objects.requireNonNull(state.dcTables[info.dcTableIndex], "JPEG缺少霍夫曼表");
        HuffmanTable ac = Objects.requireNonNull(state.acTables[info.acTableIndex], "JPEG缺少霍夫曼表");
        Arrays.fill(workspace, 0);
        state.predictors[scanIndex] += reader.receiveExtend(dc.decode(reader));
        workspace[0] = state.predictors[scanIndex] * quant[0];
        int k = 1;
        while (k < 64) {
            int rs = ac.decode(reader);
            int run = rs >> 4;
            int size = rs & 0x0F;
            if (size == 0) {
                if (run == 15) {
                    k += 16;
                    continue;
                }
                break;
            }
            k += run;
            if (k > 63) break;
            int index = ZIGZAG[k];
            workspace[index] = reader.receiveExtend(size) * quant[index];
            k++;
        }
        idct(workspace, component.plane, component.planeWidth, blockX * 8, blockY * 8, idctWorkspace);
    }

    private static void decodeAcFirst(BitReader reader, ScanState state, HuffmanTable ac, short[] coefficients, int base) {
        if (state.eobRun > 0) {
            state.eobRun--;
            return;
        }
        int k = state.ss;
        while (k <= state.se) {
            int rs = ac.decode(reader);
            int run = rs >> 4;
            int size = rs & 0x0F;
            if (size == 0) {
                if (run < 15) {
                    state.eobRun = (1 << run) - 1;
                    if (run > 0) state.eobRun += reader.readBits(run);
                    break;
                }
                k += 16;
            } else {
                k += run;
                if (k > state.se) break;
                coefficients[base + ZIGZAG[k]] = (short) (reader.receiveExtend(size) << state.al);
                k++;
            }
        }
    }

    private static void decodeAcRefine(BitReader reader, ScanState state, HuffmanTable ac, short[] coefficients, int base) {
        int bit = 1 << state.al;
        if (state.eobRun > 0) {
            state.eobRun--;
            for (int k = state.ss; k <= state.se; k++) {
                refine(reader, coefficients, base + ZIGZAG[k], bit);
            }
            return;
        }
        int k = state.ss;
        while (k <= state.se) {
            int rs = ac.decode(reader);
            int run = rs >> 4;
            int size = rs & 0x0F;
            int value = 0;
            if (size == 0) {
                if (run < 15) {
                    state.eobRun = (1 << run) - 1;
                    if (run > 0) state.eobRun += reader.readBits(run);
                    for (; k <= state.se; k++) {
                        refine(reader, coefficients, base + ZIGZAG[k], bit);
                    }
                    return;
                }
                // ZRL：跳过16个零系数位置，途中原本非零的系数仍需读取校正位
                run = 15;
            } else {
                if (size != 1) throw new IllegalArgumentException("JPEG渐进式数据损坏");
                value = reader.readBit() != 0 ? bit : -bit;
            }
            while (k <= state.se) {
                int index = base + ZIGZAG[k++];
                if (coefficients[index] != 0) {
                    if (reader.readBit() != 0 && (coefficients[index] & bit) == 0) {
                        coefficients[index] = (short) (coefficients[index] > 0
                                ? coefficients[index] + bit : coefficients[index] - bit);
                    }
                } else if (run == 0) {
                    coefficients[index] = (short) value;
                    break;
                } else {
                    run--;
                }
            }
        }
    }

    private static void refine(BitReader reader, short[] coefficients, int index, int bit) {
        if (coefficients[index] != 0 && reader.readBit() != 0 && (coefficients[index] & bit) == 0) {
            coefficients[index] = (short) (coefficients[index] > 0
                    ? coefficients[index] + bit : coefficients[index] - bit);
        }
    }

    private static void finishComponent(Component component, int[] quant) {
        int[] workspace = new int[64];
        int[] idctWorkspace = new int[64];
        for (int blockY = 0; blockY < component.blocksPerColumn; blockY++) {
            for (int blockX = 0; blockX < component.blocksPerLine; blockX++) {
                int base = (blockY * component.blocksPerLine + blockX) * 64;
                for (int i = 0; i < 64; i++) {
                    workspace[i] = component.coefficients[base + i] * quant[i];
                }
                idct(workspace, component.plane, component.planeWidth, blockX * 8, blockY * 8, idctWorkspace);
            }
        }
        component.coefficients = new short[0];
    }

    /**
     * AAN快速整数IDCT，全零AC块只做DC填充
     */
    private static void idct(int[] block, byte[] plane, int planeWidth, int x0, int y0, int[] workspace) {
        for (int i = 0; i < 8; i++) {
            int d0 = block[i];
            int d1 = block[i + 8];
            int d2 = block[i + 16];
            int d3 = block[i + 24];
            int d4 = block[i + 32];
            int d5 = block[i + 40];
            int d6 = block[i + 48];
            int d7 = block[i + 56];
            if ((d1 | d2 | d3 | d4 | d5 | d6 | d7) == 0) {
                int dc = d0 << 2;
                workspace[i] = dc;
                workspace[i + 8] = dc;
                workspace[i + 16] = dc;
                workspace[i + 24] = dc;
                workspace[i + 32] = dc;
                workspace[i + 40] = dc;
                workspace[i + 48] = dc;
                workspace[i + 56] = dc;
                continue;
            }
            int p1 = (d2 + d6) * FIX_0_541196100;
            int t2 = p1 + d6 * FIX_N_1_847759065;
            int t3 = p1 + d2 * FIX_0_765366865;
            int p2 = d0;
            int p3 = d4;
            int t0 = (p2 + p3) * 4096;
            int t1 = (p2 - p3) * 4096;
            int x0v = t0 + t3;
            int x3v = t0 - t3;
            int x1v = t1 + t2;
            int x2v = t1 - t2;
            t0 = d7;
            t1 = d5;
            t2 = d3;
            t3 = d1;
            p3 = t0 + t2;
            int p4 = t1 + t3;
            p1 = t0 + t3;
            p2 = t1 + t2;
            int p5 = (p3 + p4) * FIX_1_175875602;
            t0 = t0 * FIX_0_298631336;
            t1 = t1 * FIX_2_053119869;
            t2 = t2 * FIX_3_072711026;
            t3 = t3 * FIX_1_501321110;
            p1 = p5 + p1 * FIX_N_0_899976223;
            p2 = p5 + p2 * FIX_N_2_562915447;
            p3 = p3 * FIX_N_1_961570560;
            p4 = p4 * FIX_N_0_390180644;
            t3 += p1 + p4;
            t2 += p2 + p3;
            t1 += p2 + p4;
            t0 += p1 + p3;
            x0v += 512;
            x1v += 512;
            x2v += 512;
            x3v += 512;
            workspace[i] = (x0v + t3) >> 10;
            workspace[i + 56] = (x0v - t3) >> 10;
            workspace[i + 8] = (x1v + t2) >> 10;
            workspace[i + 48] = (x1v - t2) >> 10;
            workspace[i + 16] = (x2v + t1) >> 10;
            workspace[i + 40] = (x2v - t1) >> 10;
            workspace[i + 24] = (x3v + t0) >> 10;
            workspace[i + 32] = (x3v - t0) >> 10;
        }
        for (int i = 0; i < 8; i++) {
            int base = i * 8;
            int v0 = workspace[base];
            int v1 = workspace[base + 1];
            int v2 = workspace[base + 2];
            int v3 = workspace[base + 3];
            int v4 = workspace[base + 4];
            int v5 = workspace[base + 5];
            int v6 = workspace[base + 6];
            int v7 = workspace[base + 7];
            int p1 = (v2 + v6) * FIX_0_541196100;
            int t2 = p1 + v6 * FIX_N_1_847759065;
            int t3 = p1 + v2 * FIX_0_765366865;
            int p2 = v0;
            int p3 = v4;
            int t0 = (p2 + p3) * 4096;
            int t1 = (p2 - p3) * 4096;
            int x0v = t0 + t3;
            int x3v = t0 - t3;
            int x1v = t1 + t2;
            int x2v = t1 - t2;
            t0 = v7;
            t1 = v5;
            t2 = v3;
            t3 = v1;
            p3 = t0 + t2;
            int p4 = t1 + t3;
            p1 = t0 + t3;
            p2 = t1 + t2;
            int p5 = (p3 + p4) * FIX_1_175875602;
            t0 = t0 * FIX_0_298631336;
            t1 = t1 * FIX_2_053119869;
            t2 = t2 * FIX_3_072711026;
            t3 = t3 * FIX_1_501321110;
            p1 = p5 + p1 * FIX_N_0_899976223;
            p2 = p5 + p2 * FIX_N_2_562915447;
            p3 = p3 * FIX_N_1_961570560;
            p4 = p4 * FIX_N_0_390180644;
            t3 += p1 + p4;
            t2 += p2 + p3;
            t1 += p2 + p4;
            t0 += p1 + p3;
            x0v += 65536 + (128 << 17);
            x1v += 65536 + (128 << 17);
            x2v += 65536 + (128 << 17);
            x3v += 65536 + (128 << 17);
            int offset = (y0 + i) * planeWidth + x0;
            plane[offset] = (byte) clamp((x0v + t3) >> 17);
            plane[offset + 7] = (byte) clamp((x0v - t3) >> 17);
            plane[offset + 1] = (byte) clamp((x1v + t2) >> 17);
            plane[offset + 6] = (byte) clamp((x1v - t2) >> 17);
            plane[offset + 2] = (byte) clamp((x2v + t1) >> 17);
            plane[offset + 5] = (byte) clamp((x2v - t1) >> 17);
            plane[offset + 3] = (byte) clamp((x3v + t0) >> 17);
            plane[offset + 4] = (byte) clamp((x3v - t0) >> 17);
        }
    }

    private static PixelImage toImage(Frame frame, int adobeTransform) {
        int width = frame.width();
        int height = frame.height();
        int[] argb = new int[width * height];
        Component[] components = frame.components();
        if (components.length == 1) {
            Component gray = components[0];
            int[] xMap = sampleMap(width, gray.h, frame.maxH());
            int[] yMap = sampleMap(height, gray.v, frame.maxV());
            for (int y = 0; y < height; y++) {
                int row = yMap[y] * gray.planeWidth;
                int offset = y * width;
                for (int x = 0; x < width; x++) {
                    int value = gray.plane[row + xMap[x]] & 0xFF;
                    argb[offset + x] = 0xFF000000 | (value << 16) | (value << 8) | value;
                }
            }
        } else {
            Component yComponent = components[0];
            Component cbComponent = components[1];
            Component crComponent = components[2];
            int[] lumaX = sampleMap(width, yComponent.h, frame.maxH());
            int[] lumaY = sampleMap(height, yComponent.v, frame.maxV());
            int[] cbX = sampleMap(width, cbComponent.h, frame.maxH());
            int[] cbY = sampleMap(height, cbComponent.v, frame.maxV());
            int[] crX = sampleMap(width, crComponent.h, frame.maxH());
            int[] crY = sampleMap(height, crComponent.v, frame.maxV());
            boolean rgb = adobeTransform == 0;
            for (int y = 0; y < height; y++) {
                int lumaRow = lumaY[y] * yComponent.planeWidth;
                int cbRow = cbY[y] * cbComponent.planeWidth;
                int crRow = crY[y] * crComponent.planeWidth;
                int offset = y * width;
                for (int x = 0; x < width; x++) {
                    int yValue = yComponent.plane[lumaRow + lumaX[x]] & 0xFF;
                    int cbValue = (cbComponent.plane[cbRow + cbX[x]] & 0xFF) - 128;
                    int crValue = (crComponent.plane[crRow + crX[x]] & 0xFF) - 128;
                    int red;
                    int green;
                    int blue;
                    if (rgb) {
                        red = yValue;
                        green = cbValue + 128;
                        blue = crValue + 128;
                    } else {
                        red = clamp(yValue + ((91881 * crValue) >> 16));
                        green = clamp(yValue - ((22554 * cbValue + 46802 * crValue) >> 16));
                        blue = clamp(yValue + ((116130 * cbValue) >> 16));
                    }
                    argb[offset + x] = 0xFF000000 | (red << 16) | (green << 8) | blue;
                }
            }
        }
        return new PixelImage(width, height, argb);
    }

    private static int[] sampleMap(int size, int numerator, int denominator) {
        int[] map = new int[size];
        for (int i = 0; i < size; i++) {
            map[i] = i * numerator / denominator;
        }
        return map;
    }

    private static int clamp(int value) {
        return value < 0 ? 0 : Math.min(value, 255);
    }

    private static boolean matchesAdobe(byte[] data, int offset) {
        if (offset + 5 > data.length) return false;
        return data[offset] == 'A' && data[offset + 1] == 'd' && data[offset + 2] == 'o'
                && data[offset + 3] == 'b' && data[offset + 4] == 'e';
    }

    private static int readShort(byte[] data, int offset) {
        if (offset + 1 >= data.length) return 0;
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    /**
     * 帧信息
     */
    private record Frame(int width, int height, Component[] components, int maxH, int maxV,
                         int mcuCols, int mcuRows, boolean progressive) {

        @Nullable
        Component findComponent(int id) {
            for (Component component : components) {
                if (component.id == id) return component;
            }
            return null;
        }
    }

    /**
     * 分量信息
     */
    private static final class Component {
        final int id;
        final int h;
        final int v;
        final int quantTableIndex;
        int blocksPerLine;
        int blocksPerColumn;
        int scanBlocksPerLine;
        int scanBlocksPerColumn;
        int planeWidth;
        int planeHeight;
        byte[] plane = new byte[0];
        short[] coefficients = new short[0];

        Component(int id, int h, int v, int quantTableIndex) {
            this.id = id;
            this.h = h;
            this.v = v;
            this.quantTableIndex = quantTableIndex;
        }
    }

    /**
     * 扫描头分量信息
     */
    private record ScanInfo(Component component, int dcTableIndex, int acTableIndex) {
    }

    /**
     * 扫描解码状态
     */
    private static final class ScanState {
        final Frame frame;
        final int[][] quantTables;
        final HuffmanTable[] dcTables;
        final HuffmanTable[] acTables;
        final int[] predictors;
        final int ss;
        final int se;
        final int ah;
        final int al;
        int eobRun;

        ScanState(Frame frame, int[][] quantTables, HuffmanTable[] dcTables, HuffmanTable[] acTables,
                  int componentCount, int ss, int se, int ah, int al) {
            this.frame = frame;
            this.quantTables = quantTables;
            this.dcTables = dcTables;
            this.acTables = acTables;
            this.predictors = new int[componentCount];
            this.ss = ss;
            this.se = se;
            this.ah = ah;
            this.al = al;
        }
    }

    /**
     * 霍夫曼解码表
     */
    private static final class HuffmanTable {
        private static final int FAST_BITS = 9;
        private static final int FAST_SIZE = 1 << FAST_BITS;
        private final int[] minCode = new int[17];
        private final int[] maxCode = new int[17];
        private final int[] valPtr = new int[17];
        private final int[] values;
        private final int[] fast = new int[FAST_SIZE];

        HuffmanTable(int[] bits, int[] values) {
            this.values = values;
            int code = 0;
            int index = 0;
            for (int length = 1; length <= 16; length++) {
                valPtr[length] = index;
                minCode[length] = code;
                code += bits[length];
                index += bits[length];
                maxCode[length] = bits[length] == 0 ? -1 : code - 1;
                code <<= 1;
            }
            if (index != values.length) throw new IllegalArgumentException("JPEG霍夫曼表损坏");
            buildFast(bits);
        }

        private void buildFast(int[] bits) {
            int code = 0;
            int index = 0;
            for (int length = 1; length <= 16; length++) {
                for (int i = 0; i < bits[length]; i++) {
                    if (length <= FAST_BITS) {
                        int shift = FAST_BITS - length;
                        int base = code << shift;
                        int entry = (values[index] << 4) | length;
                        for (int k = 0; k < (1 << shift); k++) {
                            fast[base + k] = entry;
                        }
                    }
                    code++;
                    index++;
                }
                code <<= 1;
            }
        }

        int decode(BitReader reader) {
            int entry = fast[reader.peekBits9()];
            if (entry != 0) {
                reader.skip(entry & 0x0F);
                return entry >> 4;
            }
            int code = reader.readBit();
            for (int length = 1; length <= 16; length++) {
                if (code <= maxCode[length]) {
                    int index = valPtr[length] + code - minCode[length];
                    if (index < 0 || index >= values.length) break;
                    return values[index];
                }
                code = (code << 1) | reader.readBit();
            }
            throw new IllegalArgumentException("JPEG霍夫曼编码损坏");
        }
    }

    /**
     * 熵编码数据位读取器
     */
    private static final class BitReader {
        private final byte[] data;
        private int pos;
        private long buffer;
        private int bitCount;

        BitReader(byte[] data, int pos) {
            this.data = data;
            this.pos = pos;
        }

        int readBit() {
            if (bitCount == 0) fill();
            bitCount--;
            return (int) ((buffer >>> bitCount) & 1);
        }

        /**
         * 预看9位，与HuffmanTable.FAST_BITS保持一致
         */
        int peekBits9() {
            if (bitCount < 9) fill();
            return (int) ((buffer >>> (bitCount - 9)) & 0x1FF);
        }

        void skip(int count) {
            bitCount -= count;
        }

        int readBits(int count) {
            if (count == 0) return 0;
            while (bitCount < count) fill();
            bitCount -= count;
            return (int) ((buffer >>> bitCount) & ((1L << count) - 1));
        }

        int receiveExtend(int count) {
            if (count == 0) return 0;
            int value = readBits(count);
            return value < (1 << (count - 1)) ? value - (1 << count) + 1 : value;
        }

        void restart() {
            buffer = 0;
            bitCount = 0;
            while (pos < data.length && (data[pos] & 0xFF) == 0xFF) pos++;
            if (pos < data.length && (data[pos] & 0xFF) >= 0xD0 && (data[pos] & 0xFF) <= 0xD7) pos++;
        }

        int position() {
            return pos;
        }

        private void fill() {
            // 一次性填充到56位，减少跨字节标记的处理次数
            while (bitCount <= 48) {
                int value = 0;
                if (pos < data.length) {
                    value = data[pos] & 0xFF;
                    if (value == 0xFF) {
                        int next = pos + 1 < data.length ? data[pos + 1] & 0xFF : 0xD9;
                        if (next == 0x00) {
                            pos += 2;
                        } else {
                            value = 0;
                        }
                    } else {
                        pos++;
                    }
                }
                buffer = (buffer << 8) | value;
                bitCount += 8;
            }
        }
    }
}
