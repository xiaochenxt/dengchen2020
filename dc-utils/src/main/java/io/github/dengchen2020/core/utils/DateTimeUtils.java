package io.github.dengchen2020.core.utils;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.format.SignStyle;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static java.time.format.DateTimeFormatter.ISO_LOCAL_DATE;
import static java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME;
import static java.time.format.DateTimeFormatter.ISO_LOCAL_TIME;
import static java.time.temporal.ChronoField.*;

/**
 * 日期时间处理工具类
 *
 * @author xiaochen
 * @since 2022/8/19
 */
@NullMarked
public abstract class DateTimeUtils {

    /**
     * 常用日期时间格式，例如：2026-05-15 09:00:00
     */
    public static final String DEFAULT_DATETIME_PATTERN = "yyyy-MM-dd HH:mm:ss";

    /**
     * 解析yyyy-MM-dd HH:mm:ss格式的日期时间字符串
     */
    public static final DateTimeFormatter DEFAULT_DATE_TIME_FORMATTER = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .append(ISO_LOCAL_DATE)
            .appendLiteral(' ')
            .append(ISO_LOCAL_TIME)
            .toFormatter()
            .withResolverStyle(ResolverStyle.STRICT);
    /**
     * 解析yyyy/MM/dd格式的日期字符串
     */
    public static final DateTimeFormatter SLASH_DATE_FORMATTER = new DateTimeFormatterBuilder()
            .appendValue(YEAR, 4, 10, SignStyle.EXCEEDS_PAD)
            .appendLiteral('/')
            .appendValue(MONTH_OF_YEAR, 2)
            .appendLiteral('/')
            .appendValue(DAY_OF_MONTH, 2)
            .toFormatter()
            .withResolverStyle(ResolverStyle.STRICT);
    /**
     * 兼容ISO 8601基础偏移格式（如+0000）的解析器
     */
    public static final DateTimeFormatter BASIC_OFFSET_DATE_TIME_FORMATTER = new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .append(ISO_LOCAL_DATE_TIME)
            .appendPattern("[XXX][XX][X]")
            .toFormatter()
            .withResolverStyle(ResolverStyle.STRICT);

    private static final int MAX_FORMATTER_CACHE_SIZE = 64;
    private static final ConcurrentMap<String, DateTimeFormatter> dateTimeFormatterCache = new ConcurrentHashMap<>();

    public static void clearCache() {
        dateTimeFormatterCache.clear();
    }

    /**
     * 获取pattern对应的formatter，缓存最多{@link MAX_FORMATTER_CACHE_SIZE}个，
     * 超出上限后新pattern直接创建不缓存，避免动态pattern导致缓存无限增长
     */
    private static DateTimeFormatter formatter(String pattern) {
        // 缓存已满时映射函数返回null，ConcurrentHashMap不会写入该条目
        DateTimeFormatter formatter = dateTimeFormatterCache.computeIfAbsent(pattern, p ->
                dateTimeFormatterCache.size() < MAX_FORMATTER_CACHE_SIZE ? DateTimeFormatter.ofPattern(p) : null);
        return formatter != null ? formatter : DateTimeFormatter.ofPattern(pattern);
    }

    /**
     * 中国大陆标准时区
     */
    public static final ZoneId ZONE_ID_CN = ZoneId.of("Asia/Shanghai");

    /**
     * {@link LocalDateTime}转换为{@link Date}，使用系统默认时区
     * @param localDateTime {@link LocalDateTime}
     * @return {@link Date}
     */
    public static Date date(LocalDateTime localDateTime) {
        return Date.from(localDateTime.atZone(ZoneId.systemDefault()).toInstant());
    }

    /**
     * {@link ZonedDateTime}转换为{@link Date}，使用系统默认时区
     * @param zonedDateTime {@link ZonedDateTime}
     * @return {@link Date}
     */
    public static Date date(ZonedDateTime zonedDateTime) {
        return Date.from(zonedDateTime.toInstant());
    }

    /**
     * {@link OffsetDateTime}转换为{@link Date}
     * @param offsetDateTime {@link OffsetDateTime}
     * @return {@link Date}
     */
    public static Date date(OffsetDateTime offsetDateTime) {
        return Date.from(offsetDateTime.toInstant());
    }

    /**
     * {@link LocalDateTime}转换为{@link Date}
     * @param localDateTime localDateTime
     * @param zoneId 时区ID
     * @return {@link Date}
     */
    public static Date date(LocalDateTime localDateTime, ZoneId zoneId) {
        return Date.from(localDateTime.atZone(zoneId).toInstant());
    }

    /**
     * {@link LocalDate}转换为{@link Date}，使用系统默认时区
     * @param localDate {@link LocalDate}
     * @return {@link Date}
     */
    public static Date date(LocalDate localDate) {
        return date(localDate.atStartOfDay());
    }

    /**
     * {@link Date}转换为{@link LocalDateTime}，使用系统默认时区
     * @param date {@link Date}
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime localDateTime(Date date) {
        return localDateTime(date.toInstant());
    }

    /**
     * {@link ZonedDateTime}转换为{@link LocalDateTime}，使用系统默认时区
     * @param zonedDateTime {@link ZonedDateTime}
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime localDateTime(ZonedDateTime zonedDateTime) {
        return localDateTime(zonedDateTime.toInstant());
    }

    /**
     * {@link OffsetDateTime}转换为{@link LocalDateTime}，使用系统默认时区
     * @param offsetDateTime {@link OffsetDateTime}
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime localDateTime(OffsetDateTime offsetDateTime) {
        return localDateTime(offsetDateTime.toInstant());
    }

    /**
     * {@link Date}转换为{@link LocalDateTime}，使用系统默认时区
     * @param instant {@link Instant}
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime localDateTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    /**
     * 获取开始时间
     *
     * @param date 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfDay(Date date) {
        return beginOfDay(localDateTime(date));
    }

    /**
     * 获取开始时间
     *
     * @param localDateTime 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfDay(LocalDateTime localDateTime) {
        return localDateTime.with(LocalTime.MIN);
    }

    /**
     * 获取结束时间
     *
     * @param date 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime endOfDay(Date date) {
        return endOfDay(localDateTime(date));
    }

    /**
     * 获取结束时间
     *
     * @param localDateTime 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime endOfDay(LocalDateTime localDateTime) {
        return localDateTime.with(LocalTime.MAX);
    }

    /**
     * 获取日期当天的结束时间
     *
     * @param localDate 日期
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime endOfDay(LocalDate localDate) {
        return LocalDateTime.of(localDate,LocalTime.MAX);
    }

    /**
     * 第二天开始时间
     *
     * @param date 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfNextDay(Date date) {
        return beginOfNextDay(localDateTime(date));
    }

    /**
     * 第二天开始时间
     *
     * @param localDateTime 日期时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfNextDay(LocalDateTime localDateTime) {
        return localDateTime.toLocalDate().plusDays(1).atStartOfDay();
    }

    /**
     * 昨天开始时间
     *
     * @param date 时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfYesterday(Date date) {
        return beginOfYesterday(localDateTime(date));
    }

    /**
     * 昨天开始时间
     *
     * @param localDateTime 日期时间
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime beginOfYesterday(LocalDateTime localDateTime) {
        return localDateTime.toLocalDate().plusDays(-1).atStartOfDay();
    }

    /**
     * 时间差，取绝对值
     *
     * @param date  时间1
     * @param date2 时间2
     * @return long
     */
    public static long betweenMills(Date date, Date date2) {
        return Math.abs(date2.getTime() - date.getTime());
    }

    /**
     * 时间差，取绝对值
     *
     * @param localDateTime  日期时间1
     * @param localDateTime2 日期时间2
     * @return long
     */
    public static long betweenMills(LocalDateTime localDateTime, LocalDateTime localDateTime2) {
        return Math.abs(ChronoUnit.MILLIS.between(localDateTime, localDateTime2));
    }

    /**
     * 时间差，取绝对值
     *
     * @param zonedDateTime  日期时间1
     * @param zonedDateTime2 日期时间2
     * @return long
     */
    public static long betweenMills(ZonedDateTime zonedDateTime, ZonedDateTime zonedDateTime2) {
        return betweenMills(zonedDateTime.toInstant(), zonedDateTime2.toInstant());
    }

    /**
     * 时间差，取绝对值
     *
     * @param offsetDateTime  日期时间1
     * @param offsetDateTime2 日期时间2
     * @return long
     */
    public static long betweenMills(OffsetDateTime offsetDateTime, OffsetDateTime offsetDateTime2) {
        return betweenMills(offsetDateTime.toInstant(), offsetDateTime2.toInstant());
    }

    /**
     * 时间差，取绝对值
     *
     * @param instant  日期时间1
     * @param instant2 日期时间2
     * @return long
     */
    public static long betweenMills(Instant instant, Instant instant2) {
        return Math.abs(ChronoUnit.MILLIS.between(instant, instant2));
    }

    /**
     * 时间差，取绝对值
     *
     * @param date  时间1
     * @param date2 时间2
     * @return long
     */
    public static long betweenSecond(Date date, Date date2) {
        return Math.abs(date2.getTime() - date.getTime()) / 1000;
    }

    /**
     * 时间差，取绝对值
     *
     * @param localDateTime  日期时间1
     * @param localDateTime2 日期时间2
     * @return long
     */
    public static long betweenSecond(LocalDateTime localDateTime, LocalDateTime localDateTime2) {
        return Math.abs(ChronoUnit.SECONDS.between(localDateTime, localDateTime2));
    }

    /**
     * 时间差，取绝对值
     *
     * @param zonedDateTime  日期时间1
     * @param zonedDateTime2 日期时间2
     * @return long
     */
    public static long betweenSecond(ZonedDateTime zonedDateTime, ZonedDateTime zonedDateTime2) {
        return betweenSecond(zonedDateTime.toInstant(), zonedDateTime2.toInstant());
    }

    /**
     * 时间差，取绝对值
     *
     * @param offsetDateTime  日期时间1
     * @param offsetDateTime2 日期时间2
     * @return long
     */
    public static long betweenSecond(OffsetDateTime offsetDateTime, OffsetDateTime offsetDateTime2) {
        return betweenSecond(offsetDateTime.toInstant(), offsetDateTime2.toInstant());
    }

    /**
     * 时间差，取绝对值
     *
     * @param instant  日期时间1
     * @param instant2 日期时间2
     * @return long
     */
    public static long betweenSecond(Instant instant, Instant instant2) {
        return Math.abs(ChronoUnit.SECONDS.between(instant, instant2));
    }

    /**
     * 是否是同一天
     * @param localDateTime1 日期时间1
     * @param localDateTime2 日期时间2
     * @return true：是同一天，false：不是同一天
     */
    public static boolean isSameDay(LocalDateTime localDateTime1, LocalDateTime localDateTime2) {
        return localDateTime1.toLocalDate().isEqual(localDateTime2.toLocalDate());
    }

    /**
     * 是否是同一天
     * @param zonedDateTime1 日期时间1
     * @param zonedDateTime2 日期时间2
     * @param zoneId 时区 使用相同的时区才能准确判断是否在同一天
     * @return true：是同一天，false：不是同一天
     */
    public static boolean isSameDay(ZonedDateTime zonedDateTime1, ZonedDateTime zonedDateTime2, ZoneId zoneId) {
        return zonedDateTime1.withZoneSameInstant(zoneId).toLocalDate().isEqual(zonedDateTime2.withZoneSameInstant(zoneId).toLocalDate());
    }

    /**
     * 是否是同一天
     * @param offsetDateTime1 日期时间1
     * @param offsetDateTime2 日期时间2
     * @param zoneId 时区 使用相同的时区才能准确判断是否在同一天
     * @return true：是同一天，false：不是同一天
     */
    public static boolean isSameDay(OffsetDateTime offsetDateTime1, OffsetDateTime offsetDateTime2, ZoneId zoneId) {
        return offsetDateTime1.atZoneSameInstant(zoneId).toLocalDate().isEqual(offsetDateTime2.atZoneSameInstant(zoneId).toLocalDate());
    }

    /**
     * 是否是同一天
     * @param instant1 日期时间1
     * @param instant2 日期时间2
     * @param zoneId 时区 使用相同的时区才能准确判断是否在同一天
     * @return true：是同一天，false：不是同一天
     */
    public static boolean isSameDay(Instant instant1, Instant instant2, ZoneId zoneId) {
        return instant1.atZone(zoneId).toLocalDate().isEqual(instant2.atZone(zoneId).toLocalDate());
    }

    /**
     * 是否是同一天
     * @param localDate1 日期1
     * @param localDate2 日期2
     * @return true：是同一天，false：不是同一天
     */
    public static boolean isSameDay(LocalDate localDate1, LocalDate localDate2) {
        return localDate1.isEqual(localDate2);
    }

    /**
     * 时间戳转{@link ZonedDateTime}，使用系统默认时区
     * @param timestamp 时间戳
     * @return {@link ZonedDateTime}
     */
    public static ZonedDateTime zonedDateTime(long timestamp){
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault());
    }

    /**
     * 时间戳转{@link ZonedDateTime}
     * @param timestamp 时间戳
     * @param zoneId 时区ID
     * @return {@link ZonedDateTime}
     */
    public static ZonedDateTime zonedDateTime(long timestamp, ZoneId zoneId){
        return Instant.ofEpochMilli(timestamp).atZone(zoneId);
    }

    /**
     * 时间戳转{@link OffsetDateTime}，使用系统默认时区
     * @param timestamp 时间戳
     * @return {@link OffsetDateTime}
     */
    public static OffsetDateTime offsetDateTime(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toOffsetDateTime();
    }

    /**
     * 时间戳转{@link OffsetDateTime}
     * @param timestamp 时间戳
     * @param zoneId 时区ID
     * @return {@link OffsetDateTime}
     */
    public static OffsetDateTime offsetDateTime(long timestamp, ZoneId zoneId) {
        return Instant.ofEpochMilli(timestamp).atZone(zoneId).toOffsetDateTime();
    }

    /**
     * {@link ZonedDateTime}转时间戳
     * @param zonedDateTime {@link ZonedDateTime}
     * @return 时间戳
     */
    public static long timestamp(ZonedDateTime zonedDateTime){
        return zonedDateTime.toInstant().toEpochMilli();
    }

    /**
     * {@link OffsetDateTime}转时间戳
     * @param offsetDateTime {@link OffsetDateTime}
     * @return 时间戳
     */
    public static long timestamp(OffsetDateTime offsetDateTime) {
        return offsetDateTime.toInstant().toEpochMilli();
    }

    /**
     * 时间戳转{@link LocalDateTime}
     * @param timestamp 时间戳
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime localDateTime(long timestamp){
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneId.systemDefault());
    }

    /**
     * {@link LocalDateTime}转时间戳，使用系统默认时区
     * @param localDateTime {@link LocalDateTime}
     * @return 时间戳
     */
    public static long timestamp(LocalDateTime localDateTime){
        return localDateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /**
     * {@link Instant}转时间戳
     * @param instant {@link Instant}
     * @return 时间戳
     */
    public static long timestamp(Instant instant){
        return instant.toEpochMilli();
    }

    /**
     * 判断当前时间是否在指定的开始时间和结束时间范围内，支持跨天，开始时间包含在范围内，结束时间自身不包含在范围内
     * @param startTime 开始时间
     * @param endTime 结束时间
     * @param currentTime 当前时间
     * @return 如果当前时间在范围内返回 true，否则返回 false
     */
    public static boolean isWithinTimeRange(LocalTime startTime, LocalTime endTime, LocalTime currentTime) {
        if (startTime.equals(endTime)) {
            // 00:00:00-00:00:00 代表一整天，返回true
            return startTime.equals(LocalTime.MIDNIGHT);
        }
        // 正常时间范围，不跨天
        if (startTime.isBefore(endTime)) {
            return !currentTime.isBefore(startTime) && currentTime.isBefore(endTime);
        } else {
            // 跨天时间范围
            return !currentTime.isBefore(startTime) || currentTime.isBefore(endTime);
        }
    }

    /**
     * 返回当前的UTC时区时间
     * @return {@link Instant}
     */
    public static Instant nowUTC() {
        return Instant.now();
    }

    /**
     * 格式化{@link Date}为日期时间格式的字符串：
     * <p>yyyy-MM-dd HH:mm:ss</p>
     *
     * @param date 时间
     * @return {@link String}
     */
    public static String format(Date date) {
        return format(localDateTime(date));
    }

    /**
     * 格式化{@link Date}为指定格式字符串
     *
     * @param date    时间
     * @param pattern 时间格式字符串
     * @return {@link String}
     */
    public static String format(Date date, String pattern) {
        return format(localDateTime(date), pattern);
    }

    /**
     * 格式化{@link LocalDateTime}为默认格式字符串：
     * <p>yyyy-MM-dd HH:mm:ss</p>
     *
     * @param localDateTime 日期时间
     * @return {@link String}
     */
    public static String format(LocalDateTime localDateTime) {
        return formatter(DEFAULT_DATETIME_PATTERN).format(localDateTime);
    }

    /**
     * 格式化{@link LocalDateTime}为指定格式字符串
     *
     * @param localDateTime 日期时间
     * @param pattern       日期时间格式字符串
     * @return {@link String}
     */
    public static String format(LocalDateTime localDateTime, String pattern) {
        return formatter(pattern).format(localDateTime);
    }

    /**
     * 格式化{@link ZonedDateTime}为ISO偏移日期时间格式字符串，例如：2026-05-15T09:00:00+08:00
     *
     * @param zonedDateTime 日期时间
     * @return {@link String}
     */
    public static String format(ZonedDateTime zonedDateTime) {
        return zonedDateTime.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * 格式化{@link ZonedDateTime}为指定格式字符串
     *
     * @param zonedDateTime 日期时间
     * @param pattern       日期时间格式字符串
     * @return {@link String}
     */
    public static String format(ZonedDateTime zonedDateTime, String pattern) {
        return formatter(pattern).format(zonedDateTime);
    }

    /**
     * 格式化{@link OffsetDateTime}为ISO偏移日期时间格式字符串，例如：2026-05-15T09:00:00+08:00
     *
     * @param offsetDateTime 日期时间
     * @return {@link String}
     */
    public static String format(OffsetDateTime offsetDateTime) {
        return offsetDateTime.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * 格式化{@link OffsetDateTime}为指定格式字符串
     *
     * @param offsetDateTime 日期时间
     * @param pattern        日期时间格式字符串
     * @return {@link String}
     */
    public static String format(OffsetDateTime offsetDateTime, String pattern) {
        return formatter(pattern).format(offsetDateTime);
    }

    /**
     * 格式化{@link LocalDate}为指定格式字符串
     *
     * @param localDate 日期
     * @param pattern   日期格式字符串
     * @return {@link String}
     */
    public static String format(LocalDate localDate, String pattern) {
        return formatter(pattern).format(localDate);
    }

    /**
     * 格式化{@link LocalTime}为指定格式字符串
     *
     * @param localTime 时间
     * @param pattern   时间格式字符串
     * @return {@link String}
     */
    public static String format(LocalTime localTime, String pattern) {
        return formatter(pattern).format(localTime);
    }

    /**
     * 转换时间字符串为时间
     *
     * @param dateStr 待转换的字符串
     * @return {@link Date}
     */
    public static Date parse(String dateStr) {
        var localDateTime = parseDateTime(dateStr);
        return date(localDateTime);
    }

    /**
     * 转换时间字符串为时间
     *
     * @param dateStr 待转换的字符串
     * @param pattern 格式
     * @return {@link Date}
     */
    public static Date parse(String dateStr, String pattern) {
        return date(parseDateTime(dateStr, pattern));
    }

    /**
     * 转换日期时间字符串为日期时间
     *
     * @param dateStr 待转换的字符串
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime parseDateTime(String dateStr) {
        try {
            return LocalDateTime.parse(dateStr, DEFAULT_DATE_TIME_FORMATTER);
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(dateStr);
            } catch (Exception ex) {
                throw new IllegalArgumentException(dateStr + "日期转换为LocalDateTime失败", ex);
            }
        }
    }

    /**
     * 转换日期时间字符串为日期时间
     *
     * @param dateStr 待转换的字符串
     * @param pattern 格式
     * @return {@link LocalDateTime}
     */
    public static LocalDateTime parseDateTime(String dateStr, String pattern) {
        return LocalDateTime.parse(dateStr, formatter(pattern));
    }

    /**
     * 转换日期时间字符串为日期时间
     *
     * @param dateStr 待转换的字符串
     * @return {@link ZonedDateTime}
     */
    public static ZonedDateTime parseZoneDateTime(String dateStr) {
        return parseZoneDateTime(dateStr, null);
    }

    /**
     * 转换日期时间字符串为日期时间并切换时区
     *
     * @param dateStr 待转换的字符串
     * @param zoneId  目标时区，为 null 时保留原时区
     * @return {@link ZonedDateTime}
     */
    public static ZonedDateTime parseZoneDateTime(String dateStr, @Nullable ZoneId zoneId) {
        ZonedDateTime zonedDateTime;
        try {
            zonedDateTime = ZonedDateTime.parse(dateStr);
        } catch (Exception ignored) {
            try {
                zonedDateTime = OffsetDateTime.parse(dateStr, BASIC_OFFSET_DATE_TIME_FORMATTER).toZonedDateTime();
            } catch (Exception e) {
                throw new IllegalArgumentException(dateStr + "日期转换为ZonedDateTime失败", e);
            }
        }
        return zoneId == null ? zonedDateTime : zonedDateTime.withZoneSameInstant(zoneId);
    }

    /**
     * 转换日期时间字符串为日期时间，支持带偏移量的ISO格式，例如：2026-05-15T09:00:00+08:00、
     * 2026-05-15T09:00:00+0800、2026-05-15T09:00:00Z，也支持带[时区]后缀的格式，例如：2026-05-15T09:00:00+08:00[Asia/Shanghai]
     *
     * @param dateStr 待转换的字符串
     * @return {@link OffsetDateTime}
     */
    public static OffsetDateTime parseOffsetDateTime(String dateStr) {
        try {
            return OffsetDateTime.parse(dateStr);
        } catch (Exception ignored) {
        }
        try {
            return OffsetDateTime.parse(dateStr, BASIC_OFFSET_DATE_TIME_FORMATTER);
        } catch (Exception ignored) {
        }
        try {
            return ZonedDateTime.parse(dateStr).toOffsetDateTime();
        } catch (Exception e) {
            throw new IllegalArgumentException(dateStr + "日期转换为OffsetDateTime失败", e);
        }
    }

    /**
     * 转换日期时间字符串为日期时间
     *
     * @param dateStr 待转换的字符串
     * @param pattern 格式
     * @return {@link OffsetDateTime}
     */
    public static OffsetDateTime parseOffsetDateTime(String dateStr, String pattern) {
        return OffsetDateTime.parse(dateStr, formatter(pattern));
    }

    /**
     * 转换日期字符串为日期
     *
     * @param dateStr 待转换的字符串
     * @return {@link LocalDate}
     */
    public static LocalDate parseDate(String dateStr) {
        try {
            return LocalDate.parse(dateStr);
        } catch (Exception ignored) {
            try {
                return LocalDate.parse(dateStr, SLASH_DATE_FORMATTER);
            } catch (Exception e) {
                throw new IllegalArgumentException(dateStr + "日期转换为LocalDate失败", e);
            }
        }
    }

    /**
     * 转换日期字符串为日期
     *
     * @param dateStr 待转换的字符串
     * @param pattern 格式
     * @return {@link LocalDate}
     */
    public static LocalDate parseDate(String dateStr, String pattern) {
        return LocalDate.parse(dateStr, formatter(pattern));
    }

    /**
     * 转换时间字符串为时间
     *
     * @param dateStr 待转换的字符串
     * @param pattern 格式
     * @return {@link LocalTime}
     */
    public static LocalTime parseTime(String dateStr, String pattern) {
        return LocalTime.parse(dateStr, formatter(pattern));
    }

}
