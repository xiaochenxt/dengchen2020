package io.github.dengchen2020.core.utils;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link DateTimeUtils} 验证用例，纯 JDK 运行（模块未引入测试框架）
 *
 * @author xiaochen
 */
public abstract class DateTimeUtilsTest {

    private static int passed;

    public static void main(String[] args) {
        ZoneId cn = ZoneId.of("Asia/Shanghai");
        ZoneId ny = ZoneId.of("America/New_York");
        ZoneOffset p8 = ZoneOffset.ofHours(8);
        OffsetDateTime odt = OffsetDateTime.of(2026, 5, 15, 9, 0, 0, 0, p8);
        long ts = odt.toInstant().toEpochMilli();

        // 常量与当前时间
        check(DateTimeUtils.ZONE_ID_CN.equals(ZoneId.of("Asia/Shanghai")), "ZONE_ID_CN");
        Instant nowBefore = Instant.now();
        Instant nowUtc = DateTimeUtils.nowUTC();
        Instant nowAfter = Instant.now();
        check(!nowUtc.isBefore(nowBefore) && !nowUtc.isAfter(nowAfter), "nowUTC 在当前时间范围内");

        // LocalDateTime / Date / ZonedDateTime / Instant 转换
        ZoneId sys = ZoneId.systemDefault();
        LocalDateTime baseLdt = LocalDateTime.of(2026, 5, 15, 9, 0, 0);
        Date baseDate = Date.from(baseLdt.atZone(sys).toInstant());
        check(DateTimeUtils.date(baseLdt).equals(baseDate), "date(LocalDateTime)");
        check(DateTimeUtils.date(baseLdt, cn).equals(Date.from(baseLdt.atZone(cn).toInstant())), "date(LocalDateTime, ZoneId)");
        ZonedDateTime baseZdt = ZonedDateTime.of(2026, 5, 15, 9, 0, 0, 0, cn);
        check(DateTimeUtils.date(baseZdt).equals(Date.from(baseZdt.toInstant())), "date(ZonedDateTime)");
        check(DateTimeUtils.date(LocalDate.of(2026, 5, 15)).equals(Date.from(LocalDate.of(2026, 5, 15).atStartOfDay(sys).toInstant())), "date(LocalDate)");
        check(DateTimeUtils.localDateTime(baseDate).equals(baseLdt), "localDateTime(Date)");
        check(DateTimeUtils.localDateTime(baseZdt).equals(LocalDateTime.ofInstant(baseZdt.toInstant(), sys)), "localDateTime(ZonedDateTime)");
        check(DateTimeUtils.localDateTime(Instant.ofEpochMilli(ts)).equals(LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), sys)), "localDateTime(Instant)");
        check(DateTimeUtils.localDateTime(ts).equals(LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), sys)), "localDateTime(long)");
        check(DateTimeUtils.zonedDateTime(ts).equals(Instant.ofEpochMilli(ts).atZone(sys)), "zonedDateTime(long)");
        check(DateTimeUtils.zonedDateTime(ts, cn).equals(Instant.ofEpochMilli(ts).atZone(cn)), "zonedDateTime(long, ZoneId)");
        check(DateTimeUtils.timestamp(baseZdt) == ts, "timestamp(ZonedDateTime)");
        check(DateTimeUtils.timestamp(Instant.ofEpochMilli(ts)) == ts, "timestamp(Instant)");
        check(DateTimeUtils.timestamp(baseLdt) == baseLdt.atZone(sys).toInstant().toEpochMilli(), "timestamp(LocalDateTime)");
        // 1970 之前负时间戳
        LocalDateTime preEpochLdt = LocalDateTime.of(1960, 1, 2, 3, 4, 5);
        long preEpochTs = preEpochLdt.atZone(sys).toInstant().toEpochMilli();
        check(preEpochTs < 0, "负时间戳前置条件");
        check(DateTimeUtils.localDateTime(preEpochTs).equals(preEpochLdt), "负时间戳 localDateTime(long)");
        check(DateTimeUtils.date(preEpochLdt).getTime() == preEpochTs, "负时间戳 date(LocalDateTime)");
        check(DateTimeUtils.localDateTime(DateTimeUtils.date(preEpochLdt)).equals(preEpochLdt), "负时间戳 Date 往返");

        // 日界计算
        LocalDateTime midDay = LocalDateTime.of(2026, 5, 15, 13, 45, 30, 123_000_000);
        check(DateTimeUtils.beginOfDay(midDay).equals(LocalDateTime.of(2026, 5, 15, 0, 0)), "beginOfDay(LocalDateTime)");
        check(DateTimeUtils.endOfDay(midDay).equals(LocalDateTime.of(2026, 5, 15, 23, 59, 59, 999_999_999)), "endOfDay(LocalDateTime)");
        check(DateTimeUtils.beginOfDay(DateTimeUtils.date(midDay)).equals(DateTimeUtils.beginOfDay(midDay)), "beginOfDay(Date)");
        check(DateTimeUtils.endOfDay(DateTimeUtils.date(midDay)).equals(DateTimeUtils.endOfDay(midDay)), "endOfDay(Date)");
        check(DateTimeUtils.endOfDay(LocalDate.of(2026, 5, 15)).equals(LocalDateTime.of(2026, 5, 15, 23, 59, 59, 999_999_999)), "endOfDay(LocalDate)");
        check(DateTimeUtils.beginOfNextDay(LocalDateTime.of(2026, 12, 31, 23, 59, 59, 999_999_999)).equals(LocalDateTime.of(2027, 1, 1, 0, 0)), "beginOfNextDay 跨年");
        check(DateTimeUtils.beginOfNextDay(LocalDateTime.of(2024, 2, 28, 12, 0)).equals(LocalDateTime.of(2024, 2, 29, 0, 0)), "beginOfNextDay 闰日");
        check(DateTimeUtils.beginOfNextDay(DateTimeUtils.date(midDay)).equals(DateTimeUtils.beginOfNextDay(midDay)), "beginOfNextDay(Date)");
        check(DateTimeUtils.beginOfYesterday(LocalDateTime.of(2026, 1, 1, 0, 0)).equals(LocalDateTime.of(2025, 12, 31, 0, 0)), "beginOfYesterday 跨年");
        check(DateTimeUtils.beginOfYesterday(LocalDateTime.of(2024, 3, 1, 12, 0)).equals(LocalDateTime.of(2024, 2, 29, 0, 0)), "beginOfYesterday 闰日");
        check(DateTimeUtils.beginOfYesterday(DateTimeUtils.date(midDay)).equals(DateTimeUtils.beginOfYesterday(midDay)), "beginOfYesterday(Date)");

        // OffsetDateTime 转换
        check(DateTimeUtils.date(odt).equals(Date.from(odt.toInstant())), "date(OffsetDateTime)");
        check(DateTimeUtils.localDateTime(odt).equals(LocalDateTime.ofInstant(odt.toInstant(), ZoneId.systemDefault())), "localDateTime(OffsetDateTime)");
        check(DateTimeUtils.timestamp(odt) == ts, "timestamp(OffsetDateTime)");
        check(DateTimeUtils.timestamp(odt.withOffsetSameInstant(ZoneOffset.UTC)) == ts, "timestamp(OffsetDateTime) 与偏移无关");
        check(DateTimeUtils.offsetDateTime(ts, cn).equals(odt), "offsetDateTime(long, ZoneId)");
        check(DateTimeUtils.offsetDateTime(ts).equals(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toOffsetDateTime()), "offsetDateTime(long)");
        check(DateTimeUtils.offsetDateTime(Instant.parse("2026-03-08T07:30:00Z").toEpochMilli(), ny).getOffset().equals(ZoneOffset.ofHours(-4)), "offsetDateTime 夏令时");
        check(DateTimeUtils.offsetDateTime(Instant.parse("2026-01-15T12:00:00Z").toEpochMilli(), ny).getOffset().equals(ZoneOffset.ofHours(-5)), "offsetDateTime 标准时间");

        // OffsetDateTime 格式化与解析
        check(DateTimeUtils.format(odt).equals("2026-05-15T09:00:00+08:00"), "format(OffsetDateTime)");
        check(DateTimeUtils.format(odt.withOffsetSameInstant(ZoneOffset.UTC)).equals("2026-05-15T01:00:00Z"), "format(OffsetDateTime) UTC");
        check(DateTimeUtils.format(odt, "yyyy-MM-dd HH:mm:ss").equals("2026-05-15 09:00:00"), "format(OffsetDateTime, pattern)");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00+08:00").equals(odt), "parseOffsetDateTime 偏移");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T01:00:00Z").toInstant().equals(odt.toInstant()), "parseOffsetDateTime Z");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00+08:00[Asia/Shanghai]").equals(odt), "parseOffsetDateTime 带时区后缀");
        check(DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+0000").equals(OffsetDateTime.of(2026, 12, 16, 8, 16, 52, 0, ZoneOffset.UTC)), "parseOffsetDateTime 基础偏移 +0000");
        check(DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52-0830").getOffset().equals(ZoneOffset.ofHoursMinutes(-8, -30)), "parseOffsetDateTime 基础偏移 -0830");
        check(DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+08").getOffset().equals(ZoneOffset.ofHours(8)), "parseOffsetDateTime 仅小时偏移 +08");
        check(DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52.123+0000").getNano() == 123_000_000, "parseOffsetDateTime 基础偏移小数秒");
        check(DateTimeUtils.parseOffsetDateTime(DateTimeUtils.format(odt)).equals(odt), "parseOffsetDateTime 与 format 互逆");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15 09:00:00 +08:00", "yyyy-MM-dd HH:mm:ss XXX").isEqual(odt), "parseOffsetDateTime pattern");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00"), "parseOffsetDateTime 缺少偏移量拒绝");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00[Asia/Shanghai]"), "parseOffsetDateTime 仅时区后缀拒绝");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-02-30T09:00:00+08:00"), "parseOffsetDateTime 非法日期拒绝");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-02-30T08:16:52+0000"), "parseOffsetDateTime 基础偏移非法日期拒绝");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+2400"), "parseOffsetDateTime 非法偏移拒绝");

        // OffsetDateTime 间隔与同一天
        check(DateTimeUtils.betweenMills(odt, odt.plusSeconds(1)) == 1000L, "betweenMills(OffsetDateTime)");
        check(DateTimeUtils.betweenMills(odt, odt.withOffsetSameInstant(ZoneOffset.UTC).plus(Duration.ofMillis(250))) == 250L, "betweenMills(OffsetDateTime) 跨偏移");
        check(DateTimeUtils.betweenSecond(odt, odt.plus(Duration.ofMillis(1900))) == 1L, "betweenSecond(OffsetDateTime) 1.9s");
        check(DateTimeUtils.betweenSecond(odt, odt.plus(Duration.ofMillis(900))) == 0L, "betweenSecond(OffsetDateTime) 0.9s");
        check(DateTimeUtils.betweenSecond(odt.plus(Duration.ofMillis(1900)), odt) == 1L, "betweenSecond(OffsetDateTime) 反向");
        check(DateTimeUtils.isSameDay(odt, odt.withOffsetSameInstant(ZoneOffset.UTC), cn), "isSameDay(OffsetDateTime)");
        OffsetDateTime lateNy = OffsetDateTime.of(2026, 5, 15, 23, 30, 0, 0, ZoneOffset.ofHours(-2));
        OffsetDateTime earlyUtc = OffsetDateTime.of(2026, 5, 16, 3, 30, 0, 0, ZoneOffset.UTC);
        check(DateTimeUtils.isSameDay(lateNy, earlyUtc, cn), "isSameDay(OffsetDateTime) 同时区同一天");
        check(!DateTimeUtils.isSameDay(lateNy, earlyUtc, ZoneOffset.ofHours(-2)), "isSameDay(OffsetDateTime) 同时区不同天");

        // betweenSecond 亚秒截断
        check(DateTimeUtils.betweenSecond(Instant.ofEpochSecond(0, 900_000_000L), Instant.ofEpochSecond(1, 100_000_000L)) == 0L, "betweenSecond(Instant) 0.2s");
        check(DateTimeUtils.betweenSecond(Instant.ofEpochSecond(0, 100_000_000L), Instant.ofEpochSecond(1, 900_000_000L)) == 1L, "betweenSecond(Instant) 1.8s");
        check(DateTimeUtils.betweenSecond(Instant.ofEpochSecond(-1, 900_000_000L), Instant.ofEpochSecond(0, 100_000_000L)) == 0L, "betweenSecond(Instant) 负纪元 0.2s");
        check(DateTimeUtils.betweenSecond(Instant.ofEpochMilli(ts), Instant.ofEpochMilli(ts + 1999)) == DateTimeUtils.betweenSecond(new Date(ts), new Date(ts + 1999)), "betweenSecond(Instant) 与 Date 口径一致");
        ZonedDateTime zdt1 = odt.atZoneSameInstant(cn);
        ZonedDateTime zdt2 = odt.plusNanos(200_000_000L).atZoneSameInstant(ZoneOffset.UTC);
        check(DateTimeUtils.betweenSecond(zdt1, zdt2) == 0L, "betweenSecond(ZonedDateTime) 亚秒");

        // betweenMills / betweenSecond 全重载与边界
        Date d1 = new Date(1_000_000L);
        Date d2 = new Date(1_001_900L);
        check(DateTimeUtils.betweenMills(d1, d2) == 1900L, "betweenMills(Date)");
        check(DateTimeUtils.betweenMills(d2, d1) == 1900L, "betweenMills(Date) 反向");
        check(DateTimeUtils.betweenSecond(d1, d2) == 1L, "betweenSecond(Date) 1.9s 截断");
        check(DateTimeUtils.betweenMills(new Date(-1900), new Date(0)) == 1900L, "betweenMills(Date) 负时间戳");
        LocalDateTime ldtA = LocalDateTime.of(2026, 5, 15, 9, 0, 0);
        LocalDateTime ldtB = ldtA.plusNanos(1_900_000_000L);
        check(DateTimeUtils.betweenMills(ldtA, ldtB) == 1900L, "betweenMills(LocalDateTime)");
        check(DateTimeUtils.betweenMills(ldtB, ldtA) == 1900L, "betweenMills(LocalDateTime) 反向");
        check(DateTimeUtils.betweenSecond(ldtA, ldtB) == 1L, "betweenSecond(LocalDateTime)");
        check(DateTimeUtils.betweenSecond(ldtA, ldtA.plusNanos(999_999_999L)) == 0L, "betweenSecond(LocalDateTime) 亚秒");
        ZonedDateTime zdtA = ZonedDateTime.of(2026, 5, 15, 9, 0, 0, 0, cn);
        ZonedDateTime zdtB = zdtA.withZoneSameInstant(ZoneOffset.UTC).plus(Duration.ofMillis(250));
        check(DateTimeUtils.betweenMills(zdtA, zdtB) == 250L, "betweenMills(ZonedDateTime) 跨时区");
        check(DateTimeUtils.betweenSecond(zdtA, zdtA.withZoneSameInstant(ZoneOffset.UTC)) == 0L, "betweenSecond(ZonedDateTime) 同瞬间");
        Instant instA = Instant.parse("2026-05-15T09:00:00Z");
        check(DateTimeUtils.betweenMills(instA, instA.plusMillis(250)) == 250L, "betweenMills(Instant)");
        check(DateTimeUtils.betweenMills(instA.plusMillis(250), instA) == 250L, "betweenMills(Instant) 反向");
        check(DateTimeUtils.betweenSecond(instA, instA.plusSeconds(3)) == 3L, "betweenSecond(Instant)");
        // 夏令时跳变按真实时间差计算（2026-03-08 纽约 01:30 EST -> 03:30 EDT 实际间隔 1 小时）
        ZonedDateTime nyBefore = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, ny);
        ZonedDateTime nyAfter = ZonedDateTime.of(2026, 3, 8, 3, 30, 0, 0, ny);
        check(DateTimeUtils.betweenMills(nyBefore, nyAfter) == 3_600_000L, "betweenMills 夏令时真实间隔");
        check(DateTimeUtils.betweenSecond(nyBefore, nyAfter) == 3600L, "betweenSecond 夏令时真实间隔");

        // isSameDay 全重载
        check(DateTimeUtils.isSameDay(LocalDateTime.of(2026, 5, 15, 0, 0), LocalDateTime.of(2026, 5, 15, 23, 59)), "isSameDay(LocalDateTime) 同日");
        check(!DateTimeUtils.isSameDay(LocalDateTime.of(2026, 5, 15, 23, 59), LocalDateTime.of(2026, 5, 16, 0, 0)), "isSameDay(LocalDateTime) 不同日");
        Instant dayLineA = Instant.parse("2026-05-15T23:30:00Z");
        Instant dayLineB = Instant.parse("2026-05-16T00:30:00Z");
        check(!DateTimeUtils.isSameDay(dayLineA, dayLineB, ZoneOffset.UTC), "isSameDay(Instant) UTC 不同日");
        check(DateTimeUtils.isSameDay(dayLineA, dayLineB, cn), "isSameDay(Instant) 上海同日");
        ZonedDateTime dayLineZdtA = dayLineA.atZone(ZoneOffset.UTC);
        ZonedDateTime dayLineZdtB = dayLineB.atZone(ZoneOffset.UTC);
        check(!DateTimeUtils.isSameDay(dayLineZdtA, dayLineZdtB, ZoneOffset.UTC), "isSameDay(ZonedDateTime) UTC 不同日");
        check(DateTimeUtils.isSameDay(dayLineZdtA, dayLineZdtB, cn), "isSameDay(ZonedDateTime) 上海同日");
        OffsetDateTime dayLineOdtA = dayLineA.atOffset(ZoneOffset.UTC);
        OffsetDateTime dayLineOdtB = dayLineB.atOffset(ZoneOffset.UTC);
        check(!DateTimeUtils.isSameDay(dayLineOdtA, dayLineOdtB, ZoneOffset.UTC), "isSameDay(OffsetDateTime) UTC 不同日");
        check(DateTimeUtils.isSameDay(dayLineOdtA, dayLineOdtB, cn), "isSameDay(OffsetDateTime) 上海同日");
        check(DateTimeUtils.isSameDay(LocalDate.of(2026, 5, 15), LocalDate.of(2026, 5, 15)), "isSameDay(LocalDate) 同日");
        check(!DateTimeUtils.isSameDay(LocalDate.of(2026, 5, 15), LocalDate.of(2026, 5, 16)), "isSameDay(LocalDate) 不同日");

        // isWithinTimeRange
        LocalTime t0900 = LocalTime.of(9, 0);
        LocalTime t1800 = LocalTime.of(18, 0);
        check(DateTimeUtils.isWithinTimeRange(t0900, t1800, t0900), "范围内包含开始时间");
        check(DateTimeUtils.isWithinTimeRange(t0900, t1800, LocalTime.of(17, 59, 59, 999_999_999)), "范围内结束前一刻");
        check(!DateTimeUtils.isWithinTimeRange(t0900, t1800, t1800), "范围内不包含结束时间");
        check(!DateTimeUtils.isWithinTimeRange(t0900, t1800, LocalTime.of(8, 59, 59, 999_999_999)), "范围外开始前一刻");
        LocalTime t2200 = LocalTime.of(22, 0);
        LocalTime t0200 = LocalTime.of(2, 0);
        check(DateTimeUtils.isWithinTimeRange(t2200, t0200, t2200), "跨天包含开始时间");
        check(DateTimeUtils.isWithinTimeRange(t2200, t0200, LocalTime.MIDNIGHT), "跨天午夜");
        check(DateTimeUtils.isWithinTimeRange(t2200, t0200, LocalTime.of(1, 59, 59, 999_999_999)), "跨天结束前一刻");
        check(!DateTimeUtils.isWithinTimeRange(t2200, t0200, t0200), "跨天不包含结束时间");
        check(!DateTimeUtils.isWithinTimeRange(t2200, t0200, LocalTime.of(12, 0)), "跨天范围外");
        check(DateTimeUtils.isWithinTimeRange(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, LocalTime.NOON), "00:00-00:00 全天");
        check(!DateTimeUtils.isWithinTimeRange(t0900, t0900, t0900), "非零点相同起止为空范围");
        check(DateTimeUtils.isWithinTimeRange(LocalTime.MIDNIGHT, t1800, LocalTime.MIDNIGHT), "零点开始包含零点");
        check(DateTimeUtils.isWithinTimeRange(t2200, LocalTime.MIDNIGHT, LocalTime.of(23, 59, 59, 999_999_999)), "跨天结束为零点前一刻");
        check(!DateTimeUtils.isWithinTimeRange(t2200, LocalTime.MIDNIGHT, LocalTime.MIDNIGHT), "跨天结束为零点不包含零点");
        check(!DateTimeUtils.isWithinTimeRange(t2200, LocalTime.MIDNIGHT, LocalTime.of(21, 59, 59, 999_999_999)), "跨天结束为零点前范围外");

        // 严格解析
        for (String bad : new String[]{
                "2026-02-29 10:00:00", "2026-02-30 10:00:00", "2026-04-31 10:00:00", "2026-13-01 10:00:00",
                "2026-00-10 10:00:00", "2026-01-32 10:00:00", "2026-01-00 10:00:00", "2026-05-15 24:00:00", "garbage"}) {
            throwsIAEWithCause(() -> DateTimeUtils.parseDateTime(bad), "parseDateTime 拒绝非法值 " + bad);
        }
        check(DateTimeUtils.parseDateTime("2024-02-29 10:00:00").equals(LocalDateTime.of(2024, 2, 29, 10, 0)), "parseDateTime 接受闰日");
        check(DateTimeUtils.parseDateTime("2026-05-15 09:00").equals(LocalDateTime.of(2026, 5, 15, 9, 0)), "parseDateTime 无秒");
        check(DateTimeUtils.parseDateTime("2026-05-15T09:00:00").equals(LocalDateTime.of(2026, 5, 15, 9, 0)), "parseDateTime T 分隔回退");
        check(DateTimeUtils.parseDateTime("2026-05-15 09:00:00.123").equals(LocalDateTime.of(2026, 5, 15, 9, 0, 0, 123_000_000)), "parseDateTime 小数秒");
        for (String bad : new String[]{"2026/02/29", "2026/02/30", "2026/04/31", "2026/13/01", "2026/00/10", "2026/01/32", "2026/01/00", "bad"}) {
            throwsIAEWithCause(() -> DateTimeUtils.parseDate(bad), "parseDate 拒绝非法值 " + bad);
        }
        check(DateTimeUtils.parseDate("2024/02/29").equals(LocalDate.of(2024, 2, 29)), "parseDate 接受闰日");
        check(DateTimeUtils.parseDate("2026/05/15").equals(LocalDate.of(2026, 5, 15)), "parseDate 斜杠格式");
        check(DateTimeUtils.parseDate("2026-05-15").equals(LocalDate.of(2026, 5, 15)), "parseDate ISO 格式");
        throwsIAEWithCause(() -> DateTimeUtils.parseDate("2026-02-30"), "parseDate ISO 非法日期拒绝");

        // 公开 formatter 可直接使用，不依赖多格式回退
        check(LocalDateTime.parse("2026-05-15 09:00:00", DateTimeUtils.DEFAULT_DATE_TIME_FORMATTER).equals(LocalDateTime.of(2026, 5, 15, 9, 0)), "DEFAULT_DATE_TIME_FORMATTER 公开可用");
        check(LocalDate.parse("2026/05/15", DateTimeUtils.SLASH_DATE_FORMATTER).equals(LocalDate.of(2026, 5, 15)), "SLASH_DATE_FORMATTER 公开可用");
        check(OffsetDateTime.parse("2026-12-16T08:16:52+0000", DateTimeUtils.BASIC_OFFSET_DATE_TIME_FORMATTER).equals(OffsetDateTime.of(2026, 12, 16, 8, 16, 52, 0, ZoneOffset.UTC)), "BASIC_OFFSET_DATE_TIME_FORMATTER 公开可用");

        // 中国软件常见格式：yyyy-MM-dd HH:mm:ss / yyyy-MM-dd HH:mm / 毫秒等
        check(DateTimeUtils.parseDateTime("2026-05-15 00:00:00").equals(LocalDateTime.of(2026, 5, 15, 0, 0)), "默认格式零点");
        check(DateTimeUtils.parseDateTime("2026-05-15 23:59:59").equals(LocalDateTime.of(2026, 5, 15, 23, 59, 59)), "默认格式末秒");
        check(DateTimeUtils.parseDateTime("2026-01-31 23:59:59").equals(LocalDateTime.of(2026, 1, 31, 23, 59, 59)), "默认格式月末");
        check(DateTimeUtils.parseDateTime("2000-02-29 12:00:00").equals(LocalDateTime.of(2000, 2, 29, 12, 0)), "400 年闰日时间");
        check(DateTimeUtils.parseDate("9999-12-31").equals(LocalDate.of(9999, 12, 31)), "最大四位年");
        check(DateTimeUtils.parseDate("0001-01-01").equals(LocalDate.of(1, 1, 1)), "最小四位年");
        check(DateTimeUtils.parseDate("2026-01-31").equals(LocalDate.of(2026, 1, 31)), "月末 01-31");
        check(DateTimeUtils.parseDate("2026-04-30").equals(LocalDate.of(2026, 4, 30)), "月末 04-30");
        throwsIAEWithCause(() -> DateTimeUtils.parseDate("1900-02-29"), "1900 非闰日拒绝");
        check(DateTimeUtils.parseDate("2026/12/31").equals(LocalDate.of(2026, 12, 31)), "斜杠年末");
        LocalDateTime patternDateTime = LocalDateTime.of(2024, 2, 29, 23, 59, 59, 123_000_000);
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyy-MM-dd HH:mm:ss"), "yyyy-MM-dd HH:mm:ss").equals(patternDateTime.withNano(0)), "pattern yyyy-MM-dd HH:mm:ss");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyy-MM-dd HH:mm"), "yyyy-MM-dd HH:mm").equals(patternDateTime.withSecond(0).withNano(0)), "pattern yyyy-MM-dd HH:mm");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyy-MM-dd HH:mm:ss.SSS"), "yyyy-MM-dd HH:mm:ss.SSS").equals(patternDateTime), "pattern 毫秒");
        check(DateTimeUtils.parseDate(DateTimeUtils.format(patternDateTime, "yyyy/MM/dd"), "yyyy/MM/dd").equals(LocalDate.of(2024, 2, 29)), "pattern yyyy/MM/dd");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyy/MM/dd HH:mm:ss"), "yyyy/MM/dd HH:mm:ss").equals(patternDateTime.withNano(0)), "pattern yyyy/MM/dd HH:mm:ss");
        check(DateTimeUtils.parseDate(DateTimeUtils.format(patternDateTime, "yyyy年MM月dd日"), "yyyy年MM月dd日").equals(LocalDate.of(2024, 2, 29)), "pattern 中文日期");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyy年MM月dd日 HH:mm:ss"), "yyyy年MM月dd日 HH:mm:ss").equals(patternDateTime.withNano(0)), "pattern 中文日期时间");
        check(DateTimeUtils.parseDate(DateTimeUtils.format(patternDateTime, "yyyyMMdd"), "yyyyMMdd").equals(LocalDate.of(2024, 2, 29)), "pattern yyyyMMdd");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(patternDateTime, "yyyyMMddHHmmss"), "yyyyMMddHHmmss").equals(patternDateTime.withNano(0)), "pattern yyyyMMddHHmmss");
        check(DateTimeUtils.parseDate(DateTimeUtils.format(patternDateTime, "yy-MM-dd"), "yy-MM-dd").equals(LocalDate.of(2024, 2, 29)), "pattern yy-MM-dd");
        check(DateTimeUtils.parseTime(DateTimeUtils.format(patternDateTime, "HH:mm:ss"), "HH:mm:ss").equals(LocalTime.of(23, 59, 59)), "pattern HH:mm:ss");
        check(DateTimeUtils.parseTime(DateTimeUtils.format(patternDateTime, "HH:mm"), "HH:mm").equals(LocalTime.of(23, 59)), "pattern HH:mm");

        // 日期/时间取值范围全覆盖
        LocalDate calendarDate = LocalDate.of(1970, 1, 1);
        LocalDate calendarEnd = LocalDate.of(2099, 12, 31);
        while (!calendarDate.isAfter(calendarEnd)) {
            LocalDateTime dateTime = LocalDateTime.of(calendarDate, LocalTime.of(12, 34, 56));
            if (!DateTimeUtils.parseDateTime(DateTimeUtils.format(dateTime)).equals(dateTime)) {
                throw new AssertionError("FAILED: 默认格式全日期解析 " + dateTime);
            }
            if (!DateTimeUtils.parseDate(calendarDate.toString()).equals(calendarDate)) {
                throw new AssertionError("FAILED: ISO 日期全日期解析 " + calendarDate);
            }
            if (!DateTimeUtils.parseDate(DateTimeUtils.format(calendarDate, "yyyy/MM/dd")).equals(calendarDate)) {
                throw new AssertionError("FAILED: 斜杠日期全日期解析 " + calendarDate);
            }
            calendarDate = calendarDate.plusDays(1);
        }
        check(calendarDate.equals(calendarEnd.plusDays(1)), "1970-2099 全日期 ISO/斜杠解析");
        LocalDate secondsDate = LocalDate.of(2024, 2, 29);
        for (int secondOfDay = 0; secondOfDay < 86_400; secondOfDay++) {
            LocalDateTime dateTime = secondsDate.atStartOfDay().plusSeconds(secondOfDay);
            if (!DateTimeUtils.parseDateTime(DateTimeUtils.format(dateTime)).equals(dateTime)) {
                throw new AssertionError("FAILED: 全秒解析 " + dateTime);
            }
        }
        check(true, "2024-02-29 全 86400 秒解析");
        for (int milli = 0; milli < 1000; milli++) {
            LocalDateTime dateTime = LocalDateTime.of(2024, 2, 29, 23, 59, 59, milli * 1_000_000);
            String text = DateTimeUtils.format(dateTime, "yyyy-MM-dd HH:mm:ss.SSS");
            if (!DateTimeUtils.parseDateTime(text).equals(dateTime)) {
                throw new AssertionError("FAILED: 毫秒解析 " + text);
            }
        }
        check(true, "毫秒 000-999 解析");
        int[] nanoFactors = {100_000_000, 10_000_000, 1_000_000, 100_000, 10_000, 1_000, 100, 10, 1};
        for (int digits = 1; digits <= 9; digits++) {
            LocalDateTime dateTime = LocalDateTime.of(2024, 2, 29, 12, 0, 0, 123_456_789);
            String text = DateTimeUtils.format(dateTime, "yyyy-MM-dd HH:mm:ss." + "S".repeat(digits));
            int factor = nanoFactors[digits - 1];
            LocalDateTime expected = dateTime.withNano(123_456_789 / factor * factor);
            if (!DateTimeUtils.parseDateTime(text).equals(expected)) {
                throw new AssertionError("FAILED: 小数秒位数解析 " + text);
            }
        }
        check(true, "1-9 位小数秒解析");

        // 自定义 pattern 解析
        check(DateTimeUtils.parseDateTime("2026-05-15 09:08:07", "yyyy-MM-dd HH:mm:ss").equals(LocalDateTime.of(2026, 5, 15, 9, 8, 7)), "parseDateTime pattern");
        check(DateTimeUtils.parseDateTime("2026年05月15日 09:08:07", "yyyy年MM月dd日 HH:mm:ss").equals(LocalDateTime.of(2026, 5, 15, 9, 8, 7)), "parseDateTime 中文 pattern");
        check(DateTimeUtils.parseDateTime("26-05-15 09:08:07", "yy-MM-dd HH:mm:ss").equals(LocalDateTime.of(2026, 5, 15, 9, 8, 7)), "parseDateTime yy 缩写年");
        check(DateTimeUtils.parseDate("2026/05/15", "yyyy/MM/dd").equals(LocalDate.of(2026, 5, 15)), "parseDate pattern");
        check(DateTimeUtils.parseDate("2026'05'15", "yyyy''MM''dd").equals(LocalDate.of(2026, 5, 15)), "parseDate pattern 引号转义");
        check(DateTimeUtils.parseDate("2026年05月15日 y", "yyyy年MM月dd日 'y'").equals(LocalDate.of(2026, 5, 15)), "parseDate pattern 引号内 y");
        check(DateTimeUtils.parseTime("09:08:07.123", "HH:mm:ss.SSS").equals(LocalTime.of(9, 8, 7, 123_000_000)), "parseTime pattern");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15 09:08:07 +08:00", "yyyy-MM-dd HH:mm:ss XXX").equals(OffsetDateTime.of(2026, 5, 15, 9, 8, 7, 0, p8)), "parseOffsetDateTime pattern");
        check(DateTimeUtils.parse("2026/05/15 09:08:07", "yyyy/MM/dd HH:mm:ss").equals(DateTimeUtils.date(LocalDateTime.of(2026, 5, 15, 9, 8, 7))), "parse pattern");
        throwsException(DateTimeParseException.class, () -> DateTimeUtils.parseTime("25:00", "HH:mm"), "parseTime pattern 拒绝非法时间");
        throwsException(DateTimeParseException.class, () -> DateTimeUtils.parseTime("09:60", "HH:mm"), "parseTime pattern 拒绝非法分钟");

        // parseZoneDateTime
        check(DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00+08:00").toInstant().equals(odt.toInstant()), "parseZoneDateTime 偏移");
        check(DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00+08:00", ZoneOffset.UTC).equals(ZonedDateTime.of(2026, 5, 15, 1, 0, 0, 0, ZoneOffset.UTC)), "parseZoneDateTime 切换时区");
        check(DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00+08:00[Asia/Shanghai]", null).getZone().equals(cn), "parseZoneDateTime 空时区保留原时区");
        check(DateTimeUtils.parseZoneDateTime("2026-12-16T08:16:52+0000").toInstant().equals(Instant.parse("2026-12-16T08:16:52Z")), "parseZoneDateTime 基础偏移 +0000");
        check(DateTimeUtils.parseZoneDateTime("2026-12-16T08:16:52+0000", cn).equals(ZonedDateTime.of(2026, 12, 16, 16, 16, 52, 0, cn)), "parseZoneDateTime 基础偏移切换时区");
        throwsIAEWithCause(() -> DateTimeUtils.parseZoneDateTime("2026-02-30T08:16:52+0000", null), "parseZoneDateTime 基础偏移非法日期拒绝");
        check(DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00+08:00", ny).getOffset().equals(ZoneOffset.ofHours(-4)), "parseZoneDateTime 夏令时时区");
        throwsIAEWithCause(() -> DateTimeUtils.parseZoneDateTime("bad", null), "parseZoneDateTime 拒绝非法值");
        throwsIAEWithCause(() -> DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00"), "parseZoneDateTime 拒绝无偏移量");
        throwsIAEWithCause(() -> DateTimeUtils.parseZoneDateTime("2026-02-30T09:00:00+08:00", null), "parseZoneDateTime 非法日期拒绝");

        // 更多 ISO 偏移边界
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00+08:00:15").getOffset().equals(ZoneOffset.ofHoursMinutesSeconds(8, 0, 15)), "parseOffsetDateTime 偏移含秒");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00z").equals(OffsetDateTime.of(2026, 5, 15, 9, 0, 0, 0, ZoneOffset.UTC)), "parseOffsetDateTime 小写 z");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00-00:00").getOffset().getTotalSeconds() == 0, "parseOffsetDateTime -00:00 归零");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00+18:00").getOffset().equals(ZoneOffset.ofHours(18)), "parseOffsetDateTime +18:00 边界");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00-18:00").getOffset().equals(ZoneOffset.ofHours(-18)), "parseOffsetDateTime -18:00 边界");
        throwsIAEWithCause(() -> DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00+18:01"), "parseOffsetDateTime 超出偏移范围拒绝");
        check(DateTimeUtils.parseOffsetDateTime("2026-05-15T09:00:00.123456789Z").getNano() == 123_456_789, "parseOffsetDateTime 纳秒精度");
        check(DateTimeUtils.parseZoneDateTime("2026-05-15T09:00:00+08:00:15").getOffset().equals(ZoneOffset.ofHoursMinutesSeconds(8, 0, 15)), "parseZoneDateTime 偏移含秒");

        // 既有方法回归
        check(DateTimeUtils.format(LocalDateTime.of(2026, 5, 15, 9, 0, 0)).equals("2026-05-15 09:00:00"), "format(LocalDateTime)");
        check(DateTimeUtils.format(odt.atZoneSameInstant(cn)).equals("2026-05-15T09:00:00+08:00"), "format(ZonedDateTime)");
        check(DateTimeUtils.parse("2026-05-15 09:00:00").equals(DateTimeUtils.date(LocalDateTime.of(2026, 5, 15, 9, 0))), "parse(String)");
        check(DateTimeUtils.format(DateTimeUtils.parse("2026-05-15 09:00:00", "yyyy-MM-dd HH:mm:ss"), "yyyy-MM-dd HH:mm:ss").equals("2026-05-15 09:00:00"), "parse/format pattern");
        check(DateTimeUtils.format(DateTimeUtils.parseTime("09:30", "HH:mm"), "HH:mm").equals("09:30"), "parseTime");
        check(DateTimeUtils.format(LocalDate.of(2026, 5, 15), "yyyy/MM/dd").equals("2026/05/15"), "format(LocalDate)");

        // format 全重载与 pattern 转义
        check(DateTimeUtils.format(baseDate).equals(DateTimeUtils.format(baseLdt)), "format(Date)");
        check(DateTimeUtils.format(baseDate, "yyyy/MM/dd HH:mm").equals("2026/05/15 09:00"), "format(Date, pattern)");
        check(DateTimeUtils.format(baseZdt, "yyyy/MM/dd HH:mm").equals("2026/05/15 09:00"), "format(ZonedDateTime, pattern)");
        check(DateTimeUtils.format(LocalDate.of(2026, 5, 15), "yyyy年MM月dd日").equals("2026年05月15日"), "format(LocalDate, pattern)");
        check(DateTimeUtils.format(LocalTime.of(9, 8, 7, 123_000_000), "HH:mm:ss.SSS").equals("09:08:07.123"), "format(LocalTime, pattern)");
        check(DateTimeUtils.format(LocalDate.of(2026, 5, 15), "yyyy年MM月dd日 'y'").equals("2026年05月15日 y"), "format pattern 引号内 y 不替换");
        check(DateTimeUtils.format(LocalDate.of(2026, 5, 15), "yyyy''MM''dd").equals("2026'05'15"), "format pattern 双引号转义");

        // 系统默认时区变化时结果仍与当前默认时区一致
        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            check(DateTimeUtils.date(LocalDateTime.of(2026, 1, 1, 0, 0)).equals(Date.from(Instant.parse("2026-01-01T00:00:00Z"))), "UTC 默认时区 date(LocalDateTime)");
            check(DateTimeUtils.localDateTime(Date.from(Instant.parse("2026-01-01T00:00:00Z"))).equals(LocalDateTime.of(2026, 1, 1, 0, 0)), "UTC 默认时区 localDateTime(Date)");
            check(DateTimeUtils.timestamp(LocalDateTime.of(1970, 1, 1, 0, 0)) == 0L, "UTC 默认时区 timestamp(LocalDateTime)");
            check(DateTimeUtils.format(new Date(0)).equals("1970-01-01 00:00:00"), "UTC 默认时区 format(Date)");
            check(DateTimeUtils.localDateTime(0L).equals(LocalDateTime.of(1970, 1, 1, 0, 0)), "UTC 默认时区 localDateTime(long)");
            check(DateTimeUtils.date(LocalDate.of(1970, 1, 1)).getTime() == 0L, "UTC 默认时区 date(LocalDate)");
        } finally {
            TimeZone.setDefault(originalTz);
        }

        // 内存泄漏检查：动态唯一 pattern 不应让 formatter 缓存无限增长
        LocalDateTime sample = LocalDateTime.of(2026, 5, 15, 9, 0, 0);
        int initialCacheSize = cacheSize();
        String probePattern = "yyyy-MM-dd HH:mm:ss'probe'";
        check(DateTimeUtils.format(sample, probePattern).equals("2026-05-15 09:00:00probe"), "新 pattern 格式化");
        int cacheSizeAfterProbe = cacheSize();
        check(cacheSizeAfterProbe == Math.min(initialCacheSize + 1, maxCacheSize()), "新 pattern 缓存行为正确");
        check(DateTimeUtils.format(sample, probePattern).equals("2026-05-15 09:00:00probe"), "缓存命中格式化");
        check(cacheSize() == cacheSizeAfterProbe, "缓存命中不增加条目");
        throwsException(IllegalArgumentException.class, () -> DateTimeUtils.format(sample, "yyyy-MM-dd '"), "非法 pattern 拒绝");
        check(cacheSize() == cacheSizeAfterProbe, "非法 pattern 不污染缓存");
        for (int i = 0; i < 5000; i++) {
            String pattern = "yyyy-MM-dd HH:mm:ss'" + i + "'";
            String text = DateTimeUtils.format(sample, pattern);
            if (!DateTimeUtils.parseDateTime(text, pattern).equals(sample)) {
                throw new AssertionError("FAILED: 唯一 pattern 往返 " + pattern);
            }
        }
        check(cacheSize() == maxCacheSize(), "formatter 缓存达到上限后不再增长");
        check(DateTimeUtils.parseDateTime(DateTimeUtils.format(sample, "yyyyMMddHHmmssSSS'x'"), "yyyyMMddHHmmssSSS'x'").equals(sample), "缓存满后未缓存 pattern 仍可用");
        check(cacheSize() == maxCacheSize(), "缓存满后未缓存 pattern 不增加条目");

        // 并发安全
        int threads = 8;
        int loops = 20_000;
        AtomicInteger errors = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        ZoneId shanghai = ZoneId.of("Asia/Shanghai");
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        LocalDateTime ldt = LocalDateTime.of(2026, 5, 15, 9, 0, 0);
                        for (int i = 0; i < loops; i++) {
                            String s = DateTimeUtils.format(ldt);
                            if (!"2026-05-15 09:00:00".equals(s)) throw new AssertionError("format mismatch");
                            if (!DateTimeUtils.parseDateTime(s).equals(ldt)) throw new AssertionError("parseDateTime mismatch");
                            if (DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+0000").getOffset().getTotalSeconds() != 0) throw new AssertionError("basic offset mismatch");
                            if (!DateTimeUtils.parseZoneDateTime("2026-12-16T08:16:52+08:00[Asia/Shanghai]").getZone().equals(shanghai)) throw new AssertionError("zone mismatch");
                            if (!DateTimeUtils.parseDate("2026/12/16").equals(LocalDate.of(2026, 12, 16))) throw new AssertionError("parseDate mismatch");
                            if (DateTimeUtils.timestamp(ldt) != ldt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()) throw new AssertionError("timestamp mismatch");
                            DateTimeUtils.format(ldt, "yyyy/MM/dd'" + tid + "-" + (i % 50) + "'");
                        }
                    } catch (Throwable e) {
                        errors.incrementAndGet();
                        throw new RuntimeException(e);
                    }
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                try {
                    future.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    pool.shutdownNow();
                    throw new AssertionError("FAILED: 并发执行异常", e.getCause());
                } catch (Exception e) {
                    pool.shutdownNow();
                    throw new AssertionError("FAILED: 并发执行超时", e);
                }
            }
        }
        check(errors.get() == 0, "并发格式化/解析无异常");
        check(cacheSize() <= maxCacheSize() + threads, "并发下 formatter 缓存保持有界");

        // 死循环检测：畸形输入、超长输入必须在限定时间内结束
        runWithTimeout("畸形输入 fuzz", () -> {
            Random random = new Random(42);
            String alphabet = "0123456789-+:.T Z[]/abc";
            for (int i = 0; i < 20_000; i++) {
                int len = random.nextInt(64);
                StringBuilder sb = new StringBuilder(len);
                for (int j = 0; j < len; j++) {
                    sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
                }
                String s = sb.toString();
                tryParse(() -> DateTimeUtils.parseDateTime(s));
                tryParse(() -> DateTimeUtils.parseOffsetDateTime(s));
                tryParse(() -> DateTimeUtils.parseZoneDateTime(s));
                tryParse(() -> DateTimeUtils.parseDate(s));
                tryParse(() -> DateTimeUtils.parseTime(s, "HH:mm:ss"));
            }
            String patternAlphabet = "yMdHmsSXZz'[]-:./ ";
            for (int i = 0; i < 2_000; i++) {
                int len = 1 + random.nextInt(24);
                StringBuilder sb = new StringBuilder(len);
                for (int j = 0; j < len; j++) {
                    sb.append(patternAlphabet.charAt(random.nextInt(patternAlphabet.length())));
                }
                String pattern = sb.toString();
                tryParse(() -> DateTimeUtils.format(sample, pattern));
                tryParse(() -> DateTimeUtils.parseDateTime("2026-05-15 09:00:00", pattern));
                tryParse(() -> DateTimeUtils.parseDate("2026-05-15", pattern));
            }
            String huge = "2026-12-16T08:16:52+0000" + "0".repeat(100_000);
            tryParse(() -> DateTimeUtils.parseDateTime(huge));
            tryParse(() -> DateTimeUtils.parseOffsetDateTime(huge));
            tryParse(() -> DateTimeUtils.parseZoneDateTime(huge));
            tryParse(() -> DateTimeUtils.parseDate(huge));
            tryParse(() -> DateTimeUtils.parseTime(huge, "HH:mm:ss"));
        });

        // 随机合法值往返
        runWithTimeout("随机合法值往返", () -> {
            Random random = new Random(7);
            for (int i = 0; i < 20_000; i++) {
                LocalDateTime ldt = LocalDateTime.of(2020 + random.nextInt(20), 1 + random.nextInt(12), 1 + random.nextInt(28),
                        random.nextInt(24), random.nextInt(60), random.nextInt(60), random.nextInt(1_000_000_000));
                String text = DateTimeUtils.format(ldt, "yyyy-MM-dd HH:mm:ss.SSSSSSSSS");
                if (!DateTimeUtils.parseDateTime(text, "yyyy-MM-dd HH:mm:ss.SSSSSSSSS").equals(ldt)) {
                    throw new AssertionError("FAILED: 随机 LocalDateTime 往返");
                }
                OffsetDateTime randomOdt = ldt.atOffset(ZoneOffset.ofHours(random.nextInt(37) - 18));
                if (!DateTimeUtils.parseOffsetDateTime(DateTimeUtils.format(randomOdt)).equals(randomOdt)) {
                    throw new AssertionError("FAILED: 随机 OffsetDateTime 往返");
                }
                String basicOffsetText = DateTimeUtils.format(randomOdt, "yyyy-MM-dd'T'HH:mm:ss.SSSSSSSSSXX");
                if (!DateTimeUtils.parseOffsetDateTime(basicOffsetText).equals(randomOdt)) {
                    throw new AssertionError("FAILED: 基础偏移 XX 往返 " + basicOffsetText);
                }
                ZonedDateTime randomZdt = randomOdt.atZoneSameInstant(random.nextBoolean() ? cn : ny);
                String zonedText = DateTimeUtils.format(randomZdt) + "[" + randomZdt.getZone().getId() + "]";
                ZonedDateTime parsedZdt = DateTimeUtils.parseZoneDateTime(zonedText);
                if (!parsedZdt.getZone().equals(randomZdt.getZone()) || !parsedZdt.toInstant().equals(randomZdt.toInstant())) {
                    throw new AssertionError("FAILED: 随机 ZonedDateTime 往返 " + zonedText);
                }
                if (!DateTimeUtils.parseOffsetDateTime(zonedText).toInstant().equals(randomZdt.toInstant())) {
                    throw new AssertionError("FAILED: 随机 OffsetDateTime 与区域后缀互逆 " + zonedText);
                }
            }
        });

        // 性能基准（预热后统计 ns/op，宽松阈值防性能退化）
        DateTimeUtils.format(sample);
        benchmark("format(LocalDateTime)", () -> sink = DateTimeUtils.format(sample));
        benchmark("format(LocalDateTime, pattern)", () -> sink = DateTimeUtils.format(sample, "yyyy-MM-dd HH:mm:ss"));
        benchmark("parseDateTime default pattern", () -> sink = DateTimeUtils.parseDateTime("2026-12-16 08:16:52"));
        benchmark("parseDateTime pattern", () -> sink = DateTimeUtils.parseDateTime("2026-12-16 08:16:52", "yyyy-MM-dd HH:mm:ss"));
        benchmark("parseDate pattern", () -> sink = DateTimeUtils.parseDate("2026/12/16", "yyyy/MM/dd"));
        benchmark("parseOffsetDateTime pattern", () -> sink = DateTimeUtils.parseOffsetDateTime("2026-12-16 08:16:52 +08:00", "yyyy-MM-dd HH:mm:ss XXX"));
        benchmark("parseDateTime ISO T", () -> sink = DateTimeUtils.parseDateTime("2026-12-16T08:16:52"));
        benchmark("parseOffsetDateTime +08:00", () -> sink = DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+08:00"));
        benchmark("parseOffsetDateTime +0000", () -> sink = DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+0000"));
        benchmark("parseOffsetDateTime zone suffix", () -> sink = DateTimeUtils.parseOffsetDateTime("2026-12-16T08:16:52+08:00[Asia/Shanghai]"));
        benchmark("parseZoneDateTime +08:00", () -> sink = DateTimeUtils.parseZoneDateTime("2026-12-16T08:16:52+08:00"));
        benchmark("parseZoneDateTime +0000", () -> sink = DateTimeUtils.parseZoneDateTime("2026-12-16T08:16:52+0000"));
        benchmark("parseDate ISO", () -> sink = DateTimeUtils.parseDate("2026-12-16"));
        benchmark("parseDate slash", () -> sink = DateTimeUtils.parseDate("2026/12/16"));
        benchmark("date(LocalDateTime)", () -> sink = DateTimeUtils.date(sample));
        benchmark("timestamp(LocalDateTime)", () -> sink = DateTimeUtils.timestamp(sample));
        benchmark("isWithinTimeRange", () -> sink = DateTimeUtils.isWithinTimeRange(t0900, t1800, LocalTime.of(12, 0)));
        benchmark("betweenMills(LocalDateTime)", () -> sink = DateTimeUtils.betweenMills(sample, sample.plusHours(1)));
        check(sink != null, "性能测试产生有效结果");

        System.out.println("ALL PASSED (" + passed + " checks)");
    }

    private static volatile Object sink;

    private static void benchmark(String name, Runnable action) {
        int warmup = 10_000;
        int iters = 50_000;
        for (int i = 0; i < warmup; i++) {
            action.run();
        }
        long start = System.nanoTime();
        for (int i = 0; i < iters; i++) {
            action.run();
        }
        long elapsed = System.nanoTime() - start;
        double nsPerOp = elapsed / (double) iters;
        System.out.printf(Locale.ROOT, "  [perf] %-42s %7.1f ns/op%n", name, nsPerOp);
        check(nsPerOp < 50_000, "性能在宽松阈值内: " + name);
    }

    private static int cacheSize() {
        try {
            Field field = DateTimeUtils.class.getDeclaredField("dateTimeFormatterCache");
            field.setAccessible(true);
            return ((Map<?, ?>) field.get(null)).size();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("无法读取 formatter 缓存", e);
        }
    }

    private static int maxCacheSize() {
        try {
            Field field = DateTimeUtils.class.getDeclaredField("MAX_FORMATTER_CACHE_SIZE");
            field.setAccessible(true);
            return field.getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("无法读取 formatter 缓存上限", e);
        }
    }

    private static void tryParse(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ignored) {
        }
    }

    private static void runWithTimeout(String name, Runnable action) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable e) {
                failure.set(e);
            }
        }, "DateTimeUtilsTest-timeout-watchdog");
        thread.setDaemon(true);
        thread.start();
        try {
            thread.join(15_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
        if (thread.isAlive()) {
            throw new AssertionError("FAILED (疑似死循环/超时): " + name);
        }
        if (failure.get() != null) {
            throw new AssertionError("FAILED: " + name, failure.get());
        }
        passed++;
    }

    private static void check(boolean ok, String name) {
        if (!ok) {
            throw new AssertionError("FAILED: " + name);
        }
        passed++;
    }

    private static void throwsIAEWithCause(Runnable action, String name) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            check(e.getCause() != null, name + " 携带 cause");
            return;
        }
        throw new AssertionError("FAILED (未抛出异常): " + name);
    }

    private static void throwsException(Class<? extends Throwable> type, Runnable action, String name) {
        try {
            action.run();
        } catch (Throwable e) {
            if (type.isInstance(e)) {
                passed++;
                return;
            }
            throw new AssertionError("FAILED (异常类型不符，期望" + type.getSimpleName() + "，实际" + e.getClass().getSimpleName() + "): " + name, e);
        }
        throw new AssertionError("FAILED (未抛出异常): " + name);
    }

}
