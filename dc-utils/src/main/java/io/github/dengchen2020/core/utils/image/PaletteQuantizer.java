package io.github.dengchen2020.core.utils.image;

import org.jspecify.annotations.NullMarked;

import java.util.Arrays;

/**
 * PNG调色板量化器，使用中位切分生成调色板并通过LUT快速映射，纯Java实现
 *
 * @author xiaochen
 */
@NullMarked
final class PaletteQuantizer {

    /**
     * 直方图采样上限，控制内存与耗时
     */
    private static final int SAMPLE_LIMIT = 300_000;

    /**
     * LUT每个颜色通道的位数
     */
    private static final int LUT_BITS = 4;

    private static final int LUT_SIZE = 1 << (LUT_BITS * 3);

    private static final int LUT_MASK = (1 << LUT_BITS) - 1;

    /**
     * 每个通道丢弃的低位数
     */
    private static final int LUT_SHIFT = 8 - LUT_BITS;

    /**
     * LUT单元的中心偏移量
     */
    private static final int LUT_HALF = 1 << (LUT_SHIFT - 1);

    private PaletteQuantizer() {
    }

    /**
     * 调色板量化结果
     *
     * @param palette RGB调色板，每项为0xRRGGBB
     * @param indices 每个像素的调色板索引，取值0到255
     */
    record IndexedImage(int[] palette, byte[] indices) {
    }

    /**
     * 将不透明ARGB像素量化为调色板索引
     *
     * @param pixels    像素数组，alpha必须全部为255
     * @param maxColors 最大颜色数
     * @return 调色板与索引数据
     */
    static IndexedImage quantize(int[] pixels, int maxColors) {
        int[] palette = buildPalette(pixels, maxColors);
        short[] lut = buildLut(palette);
        byte[] indices = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            indices[i] = (byte) lut[lutIndex(pixels[i])];
        }
        return new IndexedImage(palette, indices);
    }

    private static int[] buildPalette(int[] pixels, int maxColors) {
        int step = Math.max(1, pixels.length / SAMPLE_LIMIT);
        int sampleCount = (int) ((pixels.length + (long) step - 1) / step);
        int[] samples = new int[sampleCount];
        for (int i = 0, j = 0; i < pixels.length; i += step, j++) {
            samples[j] = pixels[i] & 0x00FFFFFF;
        }
        Arrays.sort(samples);
        int[] colors = new int[sampleCount];
        int[] counts = new int[sampleCount];
        int unique = 0;
        for (int i = 0; i < sampleCount; ) {
            int color = samples[i];
            int j = i + 1;
            while (j < sampleCount && samples[j] == color) j++;
            colors[unique] = color;
            counts[unique] = j - i;
            unique++;
            i = j;
        }
        if (unique <= maxColors) return Arrays.copyOf(colors, unique);
        return medianCut(colors, counts, unique, maxColors);
    }

    private static int[] medianCut(int[] colors, int[] counts, int unique, int maxColors) {
        int[] order = new int[unique];
        for (int i = 0; i < unique; i++) {
            order[i] = i;
        }
        int[][] boxes = new int[maxColors][];
        long[] boxCounts = new long[maxColors];
        long total = 0;
        for (int i = 0; i < unique; i++) {
            total += counts[i];
        }
        boxes[0] = new int[]{0, unique};
        boxCounts[0] = total;
        int boxCount = 1;
        while (boxCount < maxColors) {
            int target = -1;
            long best = 0;
            for (int i = 0; i < boxCount; i++) {
                if (boxes[i][1] - boxes[i][0] < 2) continue;
                if (boxCounts[i] > best) {
                    best = boxCounts[i];
                    target = i;
                }
            }
            if (target < 0) break;
            int start = boxes[target][0];
            int end = boxes[target][1];
            sortRange(colors, order, start, end, widestChannel(colors, order, start, end));
            long half = best / 2;
            long accumulated = 0;
            int split = start;
            for (int i = start; i < end - 1; i++) {
                accumulated += counts[order[i]];
                if (accumulated >= half) {
                    split = i + 1;
                    break;
                }
            }
            if (split <= start) split = start + 1;
            if (split >= end) split = end - 1;
            long leftCount = 0;
            for (int i = start; i < split; i++) {
                leftCount += counts[order[i]];
            }
            boxes[boxCount] = new int[]{split, end};
            boxCounts[boxCount] = best - leftCount;
            boxes[target] = new int[]{start, split};
            boxCounts[target] = leftCount;
            boxCount++;
        }
        int[] palette = new int[boxCount];
        for (int i = 0; i < boxCount; i++) {
            int start = boxes[i][0];
            int end = boxes[i][1];
            long red = 0;
            long green = 0;
            long blue = 0;
            long sum = 0;
            for (int k = start; k < end; k++) {
                int color = colors[order[k]];
                long count = counts[order[k]];
                red += ((color >> 16) & 0xFF) * count;
                green += ((color >> 8) & 0xFF) * count;
                blue += (color & 0xFF) * count;
                sum += count;
            }
            palette[i] = (int) ((red / sum) << 16 | (green / sum) << 8 | (blue / sum));
        }
        return palette;
    }

    private static int widestChannel(int[] colors, int[] order, int start, int end) {
        int minRed = 255;
        int maxRed = 0;
        int minGreen = 255;
        int maxGreen = 0;
        int minBlue = 255;
        int maxBlue = 0;
        for (int i = start; i < end; i++) {
            int color = colors[order[i]];
            int red = (color >> 16) & 0xFF;
            int green = (color >> 8) & 0xFF;
            int blue = color & 0xFF;
            minRed = Math.min(minRed, red);
            maxRed = Math.max(maxRed, red);
            minGreen = Math.min(minGreen, green);
            maxGreen = Math.max(maxGreen, green);
            minBlue = Math.min(minBlue, blue);
            maxBlue = Math.max(maxBlue, blue);
        }
        int redRange = maxRed - minRed;
        int greenRange = maxGreen - minGreen;
        int blueRange = maxBlue - minBlue;
        if (redRange >= greenRange && redRange >= blueRange) return 0;
        return greenRange >= blueRange ? 1 : 2;
    }

    private static void sortRange(int[] colors, int[] order, int start, int end, int channel) {
        quickSort(colors, order, start, end - 1, channel);
    }

    private static void quickSort(int[] colors, int[] order, int low, int high, int channel) {
        while (low < high) {
            int i = low;
            int j = high;
            int pivot = channelValue(colors[order[(low + high) >>> 1]], channel);
            while (i <= j) {
                while (channelValue(colors[order[i]], channel) < pivot) i++;
                while (channelValue(colors[order[j]], channel) > pivot) j--;
                if (i <= j) {
                    int swap = order[i];
                    order[i] = order[j];
                    order[j] = swap;
                    i++;
                    j--;
                }
            }
            if (j - low < high - i) {
                if (low < j) quickSort(colors, order, low, j, channel);
                low = i;
            } else {
                if (i < high) quickSort(colors, order, i, high, channel);
                high = j;
            }
        }
    }

    private static int channelValue(int color, int channel) {
        return (color >> (16 - channel * 8)) & 0xFF;
    }

    private static short[] buildLut(int[] palette) {
        short[] lut = new short[LUT_SIZE];
        for (int i = 0; i < LUT_SIZE; i++) {
            int red = (((i >> (LUT_BITS * 2)) & LUT_MASK) << LUT_SHIFT) | LUT_HALF;
            int green = (((i >> LUT_BITS) & LUT_MASK) << LUT_SHIFT) | LUT_HALF;
            int blue = ((i & LUT_MASK) << LUT_SHIFT) | LUT_HALF;
            lut[i] = (short) nearestColor(palette, red, green, blue);
        }
        return lut;
    }

    private static int nearestColor(int[] palette, int red, int green, int blue) {
        int best = 0;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            int color = palette[i];
            int redDistance = red - ((color >> 16) & 0xFF);
            int greenDistance = green - ((color >> 8) & 0xFF);
            int blueDistance = blue - (color & 0xFF);
            long distance = (long) redDistance * redDistance
                    + (long) greenDistance * greenDistance
                    + (long) blueDistance * blueDistance;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static int lutIndex(int argb) {
        return (((argb >> (16 + LUT_SHIFT)) & LUT_MASK) << (LUT_BITS * 2))
                | (((argb >> (8 + LUT_SHIFT)) & LUT_MASK) << LUT_BITS)
                | ((argb >> LUT_SHIFT) & LUT_MASK);
    }
}
