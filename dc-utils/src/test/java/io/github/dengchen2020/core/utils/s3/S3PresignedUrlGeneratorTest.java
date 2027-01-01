package io.github.dengchen2020.core.utils.s3;

import com.sun.management.ThreadMXBean;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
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
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * {@link S3PresignedUrlGenerator} 与 aws-sdk {@link S3PresignedService} 一致性及性能验证用例，纯 JDK 运行
 *
 * @author xiaochen
 */
public abstract class S3PresignedUrlGeneratorTest {

    private static final String AK = "AKIAIOSFODNN7EXAMPLE";
    private static final String SK = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY";
    private static final String ENDPOINT = "https://s3.regru.cloud";
    private static final String REGION = "eu-central-1";
    private static final String BUCKET = "my-bucket";
    private static final String KEY = "dir/sub/file name.png";
    private static final Duration ONE_HOUR = Duration.ofHours(1);
    private static final Instant FIXED_TIME = Instant.parse("2026-12-18T02:00:00Z");
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private static int passed;
    private static final Map<String, S3PresignedService> SERVICES = new HashMap<>();

    public static void main(String[] args) {
        try {
            basicCases();
            publicApiCases();
            accessUrlCases();
            headerCases();
            queryCases();
            randomHeaderQueryCases();
            keyCases();
            bucketCases();
            bucketFuzzCases();
            endpointCases();
            regionCases();
            durationCases();
            credentialsAndTokenCases();
            localeAndTimezoneCases();
            dateAndKeyCacheCases();
            invalidInputCases();
            concurrencyCases();
            performanceCases();
            memoryLeakCases();
            infiniteLoopCases();
            System.out.println("ALL PASSED (" + passed + " checks)");
        } finally {
            SERVICES.values().forEach(S3PresignedService::close);
            SERVICES.clear();
        }
    }

    private static void basicCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);

        String sdkGet = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null);
        assertSame("GET 无定制", sdkGet, genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkGet, null));

        var sdkPutInfo = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null, null);
        assertSame("PUT 无定制", sdkPutInfo.uploadUrl(),
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkPutInfo.uploadUrl(), null));

        String sdkDisposition = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.responseContentDisposition("attachment; filename=\"a b.txt\""));
        assertSame("GET response-content-disposition",
                sdkDisposition, genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkDisposition,
                        o -> o.queryParam("response-content-disposition", "attachment; filename=\"a b.txt\"")));

        String sdkPut = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.contentType("image/png").metadata(Map.of("foo", "bar", "baz", "qux quux")), null).uploadUrl();
        assertSame("PUT Content-Type + metadata", sdkPut,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkPut, o -> o
                        .header("Content-Type", "image/png")
                        .header("x-amz-meta-foo", "bar")
                        .header("x-amz-meta-baz", "qux quux")));

        String sdkFixed = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null);
        Instant truncated = dateFromUrl(sdkFixed);
        String baseUrl = genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkFixed, null);
        assertSame("Instant 亚秒不影响签名时间", baseUrl,
                gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, truncated.plusNanos(999_999_999), null));
    }

    private static void publicApiCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, "https://cdn.example.com");
        var sdkCnameInfo = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.contentType("image/png"), "https://cdn.example.com");
        var genInfo = gen.generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR,
                o -> o.header("Content-Type", "image/png"));
        check(Objects.equals(sdkCnameInfo.accessUrl(), genInfo.accessUrl()),
                "上传访问地址与 SDK 一致");
        check("https://cdn.example.com/dir/sub/file%20name.png".equals(genInfo.accessUrl()),
                "上传访问地址使用 CNAME 域名");
        assertPublicSame("公开上传方法 URL 与 SDK 一致",
                () -> sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                        b -> b.contentType("image/png"), "https://cdn.example.com").uploadUrl(),
                () -> gen.generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR,
                        o -> o.header("Content-Type", "image/png")).uploadUrl());

        var genNoCname = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        var sdkInfo = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null, null);
        check(sdkInfo.accessUrl().equals(genNoCname.generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR).accessUrl()),
                "上传访问地址无 CNAME 与 SDK 一致");
        check("https://my-bucket.s3.regru.cloud/dir/sub/file%20name.png"
                        .equals(genNoCname.generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR).accessUrl()),
                "上传访问地址无 CNAME 使用虚拟主机风格");
        assertPublicSame("公开上传无定制 URL 与 SDK 一致",
                () -> sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null, null).uploadUrl(),
                () -> genNoCname.generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR).uploadUrl());

        assertPublicSame("公开下载方法 URL 与 SDK 一致",
                () -> sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                        b -> b.responseContentDisposition("attachment; filename=\"a b.txt\"")),
                () -> genNoCname.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR,
                        o -> o.queryParam("response-content-disposition", "attachment; filename=\"a b.txt\"")));
        assertPublicSame("公开下载无定制 URL 与 SDK 一致",
                () -> sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null),
                () -> genNoCname.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR));
        assertPublicSame("CNAME 配置不影响下载 URL",
                () -> sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null),
                () -> gen.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR));
    }

    @SuppressWarnings("HttpUrlsUsage")
    private static void accessUrlCases() {
        String[][] cases = {
                {"https://example.com/s3", null, "my.bucket", "目录/文件 名.txt"},
                {"https://example.com/s3/", null, BUCKET, KEY},
                {"https://example.com/s3", "https://cdn.example.com/", BUCKET, KEY},
                {"https://example.com/s3/", "https://cdn.example.com", "my.bucket", "目录/文件 名.txt"}
        };
        for (String[] c : cases) {
            var sdkInfo = sdkPut(c[0], REGION, c[2], c[3], ONE_HOUR, null, c[1]);
            var genInfo = new S3PresignedUrlGenerator(c[0], AK, SK, REGION, c[1])
                    .generatePresignedUploadUrl(c[2], c[3], ONE_HOUR);
            check(Objects.equals(sdkInfo.accessUrl(), genInfo.accessUrl()),
                    "访问地址拼接一致: endpoint=" + c[0] + " cname=" + c[1]);
        }

        var aliGen = new S3PresignedUrlGenerator("https://eu-central-1.oss.aliyuncs.com", AK, SK, "eu-central-1", null);
        var aliInfo = aliGen.generatePresignedUploadUrl("dusa-bucket",
                "h5/test/20261221/a_140953137746053.jpg", ONE_HOUR);
        check("https://dusa-bucket.eu-central-1.oss.aliyuncs.com/h5/test/20261221/a_140953137746053.jpg"
                        .equals(aliInfo.accessUrl()),
                "阿里云 OSS 访问地址使用虚拟主机格式");
        check(aliInfo.uploadUrl().startsWith(aliInfo.accessUrl() + "?"),
                "上传链接与访问地址 Host 和路径一致");
        var aliCnameInfo = new S3PresignedUrlGenerator("https://eu-central-1.oss.aliyuncs.com", AK, SK, "eu-central-1",
                "https://cdn.example.com")
                .generatePresignedUploadUrl("dusa-bucket", "h5/test/20261221/a_140953137746053.jpg", ONE_HOUR);
        check("https://cdn.example.com/h5/test/20261221/a_140953137746053.jpg".equals(aliCnameInfo.accessUrl()),
                "CNAME 访问地址直接使用 CDN 域名");

        var pathStyleInfo = new S3PresignedUrlGenerator("https://example.com/s3", AK, SK, REGION, null)
                .generatePresignedUploadUrl("my.bucket", KEY, ONE_HOUR);
        check("https://example.com/s3/my.bucket/dir/sub/file%20name.png".equals(pathStyleInfo.accessUrl()),
                "HTTPS 含点桶名访问地址保持路径风格");
        var ipInfo = new S3PresignedUrlGenerator("http://127.0.0.1:9000", AK, SK, REGION, null)
                .generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR);
        check("http://127.0.0.1:9000/my-bucket/dir/sub/file%20name.png".equals(ipInfo.accessUrl()),
                "IP 端点访问地址保持路径风格");
        var pathPrefixInfo = new S3PresignedUrlGenerator("https://example.com/s3/", AK, SK, REGION, null)
                .generatePresignedUploadUrl(BUCKET, KEY, ONE_HOUR);
        check("https://my-bucket.example.com/s3/dir/sub/file%20name.png".equals(pathPrefixInfo.accessUrl()),
                "带路径前缀端点访问地址保留前缀");
        var httpDottedInfo = new S3PresignedUrlGenerator("http://example.com", AK, SK, REGION, null)
                .generatePresignedUploadUrl("my.bucket", KEY, ONE_HOUR);
        check("http://my.bucket.example.com/dir/sub/file%20name.png".equals(httpDottedInfo.accessUrl()),
                "HTTP 含点桶名访问地址使用虚拟主机风格");

        var questionGen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        var questionSdk = sdkPut(ENDPOINT, REGION, BUCKET, "a?b.txt", ONE_HOUR, null, null);
        var questionInfo = questionGen.generatePresignedUploadUrl(BUCKET, "a?b.txt", ONE_HOUR);
        check(questionSdk.accessUrl().equals(questionInfo.accessUrl()),
                "含问号 key 访问地址与 SDK 封装一致");
        check("https://my-bucket.s3.regru.cloud/a%3Fb.txt".equals(questionInfo.accessUrl()),
                "含问号 key 访问地址完整保留");
    }

    private static void headerCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);

        String sdkWhitespace = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("X-Custom", "  a  b\tc \n d  ")), null).uploadUrl();
        assertSame("header 空白归一化", sdkWhitespace,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkWhitespace,
                        o -> o.header("X-Custom", "  a  b\tc \n d  ")));

        String sdkIgnored = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c
                        .putHeader("User-Agent", "ua")
                        .putHeader("Connection", "keep-alive")
                        .putHeader("Expect", "100-continue")
                        .putHeader("Transfer-Encoding", "chunked")
                        .putHeader("X-Amzn-Trace-Id", "abc")
                        .putHeader("X-Forwarded-For", "1.2.3.4")
                        .putHeader("x-amz-content-sha256", "not-unsigned-payload")
                        .putHeader("X-Keep", "yes")), null).uploadUrl();
        assertSame("header 忽略集合与 x-amz-content-sha256", sdkIgnored,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkIgnored, o -> o
                        .header("User-Agent", "ua")
                        .header("Connection", "keep-alive")
                        .header("Expect", "100-continue")
                        .header("Transfer-Encoding", "chunked")
                        .header("X-Amzn-Trace-Id", "abc")
                        .header("X-Forwarded-For", "1.2.3.4")
                        .header("x-amz-content-sha256", "not-unsigned-payload")
                        .header("X-Keep", "yes")));

        String sdkCase = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("Content-Type", "a/b")), null).uploadUrl();
        assertSame("header 名称大小写不敏感", sdkCase,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkCase, o -> o.header("content-type", "a/b")));

        String sdkHost = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("Host", "custom.example.com")), null).uploadUrl();
        assertSame("显式 Host header 参与签名", sdkHost,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkHost,
                        o -> o.header("Host", "custom.example.com")));

        String sdkEmpty = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("X-Empty", "").putHeader("X-Blank", " \t\n ")),
                null).uploadUrl();
        assertSame("header 空值与全空白值", sdkEmpty,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkEmpty,
                        o -> o.header("X-Empty", "").header("X-Blank", " \t\n ")));

        String sdkUnicode = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("X-Unicode", "值\t测试  OK")), null).uploadUrl();
        assertSame("header 非 ASCII 值", sdkUnicode,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkUnicode,
                        o -> o.header("X-Unicode", "值\t测试  OK")));

        String allWhitespace = " \t\n\u000B\f\r a \u000B b \r\n\t ";
        String sdkAllWhitespace = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("X-Whitespace", allWhitespace)), null).uploadUrl();
        assertSame("header 全空白字符归一化", sdkAllWhitespace,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkAllWhitespace,
                        o -> o.header("X-Whitespace", allWhitespace)));

        String sdkDupHeader = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putHeader("X-Dup", "1").putHeader("x-dup", "2")),
                null).uploadUrl();
        assertSame("header 同名异大小写覆盖", sdkDupHeader,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkDupHeader,
                        o -> o.header("X-Dup", "1").header("x-dup", "2")));

        String sdkGetHeaders = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, b -> b
                .range("bytes=0-99")
                .ifMatch("\"etag\"")
                .ifModifiedSince(Instant.parse("2026-01-02T03:04:05Z")));
        assertSame("GET 模型 header 与日期格式", sdkGetHeaders,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkGetHeaders, o -> o
                        .header("Range", "bytes=0-99")
                        .header("If-Match", "\"etag\"")
                        .header("If-Modified-Since", "Fri, 02 Jan 2026 03:04:05 GMT")));

        String sdkPutHeaders = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, b -> b
                .acl("public-read")
                .cacheControl("max-age=3600")
                .contentDisposition("attachment; filename=\"a b.txt\"")
                .contentEncoding("gzip")
                .contentLanguage("zh-CN")
                .contentMD5("1B2M2Y8AsgTpgAmY7PhCfg==")
                .contentType("application/octet-stream")
                .storageClass("STANDARD_IA")
                .serverSideEncryption("AES256")
                .metadata(Map.of("owner", "小郴", "note", "a  b")), null).uploadUrl();
        assertSame("PUT 模型 header 全量映射", sdkPutHeaders,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkPutHeaders, o -> o
                        .header("x-amz-acl", "public-read")
                        .header("Cache-Control", "max-age=3600")
                        .header("Content-Disposition", "attachment; filename=\"a b.txt\"")
                        .header("Content-Encoding", "gzip")
                        .header("Content-Language", "zh-CN")
                        .header("Content-MD5", "1B2M2Y8AsgTpgAmY7PhCfg==")
                        .header("Content-Type", "application/octet-stream")
                        .header("x-amz-storage-class", "STANDARD_IA")
                        .header("x-amz-server-side-encryption", "AES256")
                        .header("x-amz-meta-owner", "小郴")
                        .header("x-amz-meta-note", "a  b")));

        var manyHeaders = new LinkedHashMap<String, String>();
        for (int i = 0; i < 30; i++) {
            manyHeaders.put("X-Multi-" + i, "value-" + i + "  with spaces");
        }
        String sdkManyHeaders = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> manyHeaders.forEach(c::putHeader)), null).uploadUrl();
        assertSame("多 header 排序与规范化", sdkManyHeaders,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkManyHeaders, o -> manyHeaders.forEach(o::header)));
    }

    private static void queryCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);

        String sdkVersion = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, b -> b.versionId("v 1+2/3"));
        assertSame("单 query 参数 versionId", sdkVersion,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkVersion, o -> o.queryParam("versionId", "v 1+2/3")));

        String sdkPutQuery = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putRawQueryParameter("my key", "my value/&=")), null).uploadUrl();
        assertSame("自定义 query 参数编码", sdkPutQuery,
                genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkPutQuery,
                        o -> o.queryParam("my key", "my value/&=")));

        String sdkEmptyName = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putRawQueryParameter("", "v")));
        assertSame("空名称 query 参数", sdkEmptyName,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkEmptyName, o -> o.queryParam("", "v")));

        String sdkMulti = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.versionId("v 1+2/3").responseContentType("text/plain"));
        String genMulti = genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkMulti, o -> o
                .queryParam("versionId", "v 1+2/3")
                .queryParam("response-content-type", "text/plain"));
        assertSameSemantics("多 query 参数(GET)签名一致（顺序无关）", sdkMulti, genMulti);

        String sdkPutMulti = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c
                        .putRawQueryParameter("b", "2")
                        .putRawQueryParameter("a", "1")), null).uploadUrl();
        String genPutMulti = genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdkPutMulti, o -> o
                .queryParam("b", "2")
                .queryParam("a", "1"));
        assertSameSemantics("多 query 参数(PUT)签名一致（顺序无关）", sdkPutMulti, genPutMulti);

        String sdkDupQuery = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c
                        .putRawQueryParameter("k", "1")
                        .putRawQueryParameter("k", "2")));
        assertSame("同名 query 参数覆盖", sdkDupQuery,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkDupQuery, o -> o
                        .queryParam("k", "1")
                        .queryParam("k", "2")));

        String sdkAllQuery = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, b -> b
                .responseCacheControl("no-cache")
                .responseContentDisposition("inline")
                .responseContentEncoding("identity")
                .responseContentLanguage("zh-CN")
                .responseContentType("text/plain; charset=utf-8")
                .versionId("v1")
                .partNumber(2));
        assertSame("GetObject 全 query 字段", sdkAllQuery,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkAllQuery, o -> o
                        .queryParam("response-cache-control", "no-cache")
                        .queryParam("response-content-disposition", "inline")
                        .queryParam("response-content-encoding", "identity")
                        .queryParam("response-content-language", "zh-CN")
                        .queryParam("response-content-type", "text/plain; charset=utf-8")
                        .queryParam("versionId", "v1")
                        .queryParam("partNumber", "2")));

        String sdkEmptyValue = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putRawQueryParameter("empty", "")));
        assertSame("空值 query 参数", sdkEmptyValue,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkEmptyValue, o -> o.queryParam("empty", "")));

        String sdkUnicodeQuery = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> c.putRawQueryParameter("q", "中文 😀 +/=")));
        assertSame("query 非 ASCII 与保留字符编码", sdkUnicodeQuery,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkUnicodeQuery,
                        o -> o.queryParam("q", "中文 😀 +/=")));

        var manyQueries = new LinkedHashMap<String, String>();
        for (int i = 0; i < 20; i++) {
            manyQueries.put("q-" + i, "value " + i + "/+");
        }
        String sdkManyQueries = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                b -> b.overrideConfiguration(c -> manyQueries.forEach(c::putRawQueryParameter)));
        assertSameSemantics("多 query 参数排序与编码", sdkManyQueries,
                genUrl(gen, "GET", BUCKET, KEY, ONE_HOUR, sdkManyQueries, o -> manyQueries.forEach(o::queryParam)));
    }

    private static void keyCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        String[] keys = {
                "a.txt", "dir/sub/a.txt", "a b.txt", "中文/文件 名.txt", "a+b.txt", "a*b.txt",
                "a~b.txt", "a(b).txt", "a'b.txt", "a!b.txt", "a,b;b=c&d.txt", "a%20b.txt", "a#b.txt",
                "a?b.txt", "a\\b.txt", "a:b@c.txt", "emoji-😀.txt", "a//b.txt", "/a.txt", "a/", "..", ".",
                "a/../b.txt", "./a.txt", "a/./b/../c", " leading.txt", "trailing.txt ", "pct-%E4%B8%AD.txt",
                "double space  x.txt", "a\tb.txt", "a\nb.txt", "a\"b.txt", "a<b>c.txt", "a{b}.txt", "a|b.txt",
                "a^b.txt", "a$b.txt"
        };
        for (String key : keys) {
            String sdk = sdkGet(ENDPOINT, REGION, BUCKET, key, ONE_HOUR, null);
            assertSame("key=" + escape(key), sdk, genUrl(gen, "GET", BUCKET, key, ONE_HOUR, sdk, null));
        }
    }

    private static void bucketCases() {
        String[] buckets = {
                "my.bucket", "MyBucket", "my_bucket", "ab", "abc", "a".repeat(63), "a".repeat(64),
                "a".repeat(61) + ".b", "a".repeat(60) + "..b", "a" + "-".repeat(61) + "b",
                "-bucket", "bucket-", "abc123", "192.168.1.1", "000.1.1.1", "999.1.1.1"
        };
        for (String bucket : buckets) {
            String sdk = sdkGet(ENDPOINT, REGION, bucket, "a.txt", ONE_HOUR, null);
            var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
            assertSame("bucket=" + bucket, sdk, genUrl(gen, "GET", bucket, "a.txt", ONE_HOUR, sdk, null));
        }
    }

    @SuppressWarnings("HttpUrlsUsage")
    private static void bucketFuzzCases() {
        var random = new Random(20261218L);
        String alphabet = "abcxyzABCXYZ0129.-_";
        for (int i = 0; i < 300; i++) {
            String bucket = randomString(random, alphabet, 1 + random.nextInt(12));
            for (String endpoint : new String[]{"https://s3.regru.cloud", "http://example.com"}) {
                String sdk = sdkGet(endpoint, REGION, bucket, "a.txt", ONE_HOUR, null);
                var gen = new S3PresignedUrlGenerator(endpoint, AK, SK, REGION, null);
                assertSame("fuzz bucket=" + bucket + " @" + endpoint, sdk,
                        genUrl(gen, "GET", bucket, "a.txt", ONE_HOUR, sdk, null));
            }
        }
    }

    private static void randomHeaderQueryCases() {
        var random = new Random(20261219L);
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        String headerValueAlphabet = "abc XYZ019-_.~/?:%+*=,;\t\n中文";
        String queryAlphabet = "abcXYZ019-_.~ ";
        for (int i = 0; i < 80; i++) {
            var headers = new LinkedHashMap<String, String>();
            var queries = new LinkedHashMap<String, String>();
            for (int j = 0, count = random.nextInt(5); j < count; j++) {
                String name = random.nextBoolean() ? "X-H-" + j : "x-h-" + j;
                headers.put(name, randomString(random, headerValueAlphabet, random.nextInt(20)));
            }
            for (int j = 0, count = random.nextInt(5); j < count; j++) {
                String name = randomString(random, queryAlphabet, 1 + random.nextInt(6));
                queries.put(name, randomString(random, headerValueAlphabet, random.nextInt(20)));
            }
            String sdk = sdkPut(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR,
                    b -> b.overrideConfiguration(c -> {
                        headers.forEach(c::putHeader);
                        queries.forEach(c::putRawQueryParameter);
                    }), null).uploadUrl();
            String genUrl = genUrl(gen, "PUT", BUCKET, KEY, ONE_HOUR, sdk, o -> {
                headers.forEach(o::header);
                queries.forEach(o::queryParam);
            });
            assertSameSemantics("random headers/queries #" + i, sdk, genUrl);
        }
    }

    @SuppressWarnings("HttpUrlsUsage")
    private static void endpointCases() {
        String[][] cases = {
                {"https://example.com/", "my-bucket", "a.txt"},
                {"https://example.com/", "my.bucket", "a.txt"},
                {"https://example.com/", "my-bucket", "/lead.txt"},
                {"https://example.com/s3", "my-bucket", "a.txt"},
                {"https://example.com/s3", "my.bucket", "a.txt"},
                {"https://example.com/s3", "my-bucket", "/lead.txt"},
                {"https://example.com/s3/", "my-bucket", "a.txt"},
                {"https://example.com/s3//", "my-bucket", "a.txt"},
                {"https://example.com/s3//", "my.bucket", "/lead.txt"},
                {"https://example.com/prefix", "my.bucket", "/lead.txt"},
                {"https://example.com/prefix/", "my.bucket", "/lead.txt"},
                {"https://example.com//prefix", "my-bucket", "a.txt"},
                {"https://example.com//prefix/", "my.bucket", "a.txt"},
                {"https://example.com//prefix/", "my-bucket", "/lead.txt"},
                {"https://example.com/a%20b", "my-bucket", "dir/a b.txt"},
                {"http://localhost:9000", "my-bucket", "a.txt"},
                {"http://localhost:9000", "my.bucket", "a.txt"},
                {"http://example.com", "my.bucket", "a.txt"},
                {"http://example.com", "my.bucket.more", "dir/a b.txt"},
                {"http://example.com", "a--b.c", "a.txt"},
                {"http://example.com", "a.b..c", "a.txt"},
                {"http://example.com", "a.b-.c", "a.txt"},
                {"http://example.com", "a.b.-c", "a.txt"},
                {"http://example.com", "999.999.999.999", "a.txt"},
                {"http://example.com", "000.1.1.1", "a.txt"},
                {"http://example.com", "001.2.3.4", "a.txt"},
                {"http://example.com", "10.0.0.1", "a.txt"},
                {"http://example.com", "0.0.0.0", "a.txt"},
                {"http://example.com", "255.255.255.255", "a.txt"},
                {"http://example.com", "255.256.1.1", "a.txt"},
                {"http://example.com", "0000.1.1.1", "a.txt"},
                {"http://example.com", "01.2.3.4", "a.txt"},
                {"http://example.com", "1.2.3", "a.txt"},
                {"http://example.com", "1.2.3.4.5", "a.txt"},
                {"http://example.com", "a".repeat(61) + ".b", "a.txt"},
                {"http://example.com", "a".repeat(60) + "..b", "a.txt"},
                {"http://example.com", "a.b-", "a.txt"},
                {"http://example.com", "-a.b", "a.txt"},
                {"http://example.com", "a.b.", "a.txt"},
                {"http://example.com", ".a.b", "a.txt"},
                {"http://example.com", "A.B", "a.txt"},
                {"http://example.com", "a_b.c", "a.txt"},
                {"http://127.0.0.1:9000", "my-bucket", "a.txt"},
                {"http://255.255.255.255", "my-bucket", "a.txt"},
                {"http://0.0.0.0", "my-bucket", "a.txt"},
                {"http://127.0.0.1:9000", "my-bucket", "/lead.txt"},
                {"http://127.0.0.1:9000/prefix", "my-bucket", "a.txt"},
                {"http://127.0.0.1:9000/prefix", "my-bucket", "/lead.txt"},
                {"http://127.0.0.1:9000/prefix/", "my-bucket", "/lead.txt"},
                {"http://[::1]:9000", "my-bucket", "a.txt"},
                {"http://[::1]:9000/prefix", "my-bucket", "a.txt"},
                {"https://[2001:db8::1]:9443/", "my-bucket", "a.txt"},
                {"https://[2001:db8::1]:9443/", "my.bucket", "a.txt"},
                {"HTTPS://S3.REGru.CLOUD", "my-bucket", "a.txt"},
                {"https://EXAMPLE.com:443/prefix", "my-bucket", "a.txt"},
                {"http://example.com:80", "my-bucket", "a.txt"},
                {"http://example.com:443", "my-bucket", "a.txt"},
                {"https://example.com:80", "my-bucket", "a.txt"},
                {"https://example.com:8443", "my-bucket", "a.txt"},
                {"https://s3.regru.cloud:443", "my-bucket", "a.txt"}
        };
        for (String[] c : cases) {
            String sdk = sdkGet(c[0], REGION, c[1], c[2], ONE_HOUR, null);
            var gen = new S3PresignedUrlGenerator(c[0], AK, SK, REGION, null);
            assertSame("endpoint=" + c[0] + " bucket=" + c[1] + " key=" + escape(c[2]),
                    sdk, genUrl(gen, "GET", c[1], c[2], ONE_HOUR, sdk, null));
        }
        String putEndpoint = "https://example.com/s3";
        String putRegion = "us-west-2";
        String putBucket = "my.bucket";
        String putKey = "dir/a b.txt";
        Duration putDuration = Duration.ofMinutes(15);
        String sdkPutUrl = sdkPut(putEndpoint, putRegion, putBucket, putKey, putDuration,
                b -> b.contentType("text/plain"), null).uploadUrl();
        var genPut = new S3PresignedUrlGenerator(putEndpoint, AK, SK, putRegion, null);
        assertSame("PUT endpoint/region/bucket/key/duration 变体", sdkPutUrl,
                genUrl(genPut, "PUT", putBucket, putKey, putDuration, sdkPutUrl,
                        o -> o.header("Content-Type", "text/plain")));
    }

    private static void regionCases() {
        String[] regions = {"us-east-1", "us-west-2", "ru-1", "aws-global", "cn-north-1"};
        for (String region : regions) {
            String sdk = sdkGet(ENDPOINT, region, BUCKET, "a.txt", ONE_HOUR, null);
            var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, region, null);
            assertSame("region=" + region, sdk, genUrl(gen, "GET", BUCKET, "a.txt", ONE_HOUR, sdk, null));
        }
    }

    private static void credentialsAndTokenCases() {
        String specialAk = "AK+IA/IOSFODNN7EXAMPLE";
        String specialSk = "wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY";
        String sdkSpecial;
        try (var svc = new S3PresignedService(ENDPOINT, specialAk, specialSk, Region.of(REGION), null)) {
            sdkSpecial = svc.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR, null);
        }
        var genSpecial = new S3PresignedUrlGenerator(ENDPOINT, specialAk, specialSk, REGION, null);
        assertSame("凭证含特殊字符", sdkSpecial, genUrl(genSpecial, "GET", BUCKET, KEY, ONE_HOUR, sdkSpecial, null));

        String paddedAk = " \tAKIAIOSFODNN7EXAMPLE\n";
        String paddedSk = "  wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY \t";
        String sdkPadded;
        try (var svc = new S3PresignedService(ENDPOINT, paddedAk, paddedSk, Region.of(REGION), null)) {
            sdkPadded = svc.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR, null);
        }
        var genPadded = new S3PresignedUrlGenerator(ENDPOINT, paddedAk, paddedSk, REGION, null);
        assertSame("凭证首尾空白与 SDK 一致", sdkPadded,
                genUrl(genPadded, "GET", BUCKET, KEY, ONE_HOUR, sdkPadded, null));

        String unicodeSk = "密钥+/😀";
        String sdkUnicodeSecret;
        try (var svc = new S3PresignedService(ENDPOINT, AK, unicodeSk, Region.of(REGION), null)) {
            sdkUnicodeSecret = svc.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR, null);
        }
        var genUnicodeSecret = new S3PresignedUrlGenerator(ENDPOINT, AK, unicodeSk, REGION, null);
        assertSame("非 ASCII secretKey", sdkUnicodeSecret,
                genUrl(genUnicodeSecret, "GET", BUCKET, KEY, ONE_HOUR, sdkUnicodeSecret, null));

        String token = "session+token/==";
        String sdkToken;
        try (var svc = new S3PresignedService(ENDPOINT,
                StaticCredentialsProvider.create(AwsSessionCredentials.create(AK, SK, token)),
                Region.of(REGION), null)) {
            sdkToken = svc.generatePresignedDownloadUrl(BUCKET, KEY, ONE_HOUR, null);
        }
        var genToken = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        assertSame("STS session token", sdkToken, genUrl(genToken, "GET", BUCKET, KEY, ONE_HOUR, sdkToken,
                o -> o.queryParam("X-Amz-Security-Token", token)));
    }

    private static void localeAndTimezoneCases() {
        Locale oldLocale = Locale.getDefault();
        TimeZone oldTimezone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            String sdk = sdkGet(ENDPOINT, REGION, BUCKET, "a.txt", ONE_HOUR,
                    b -> b.overrideConfiguration(c -> c.putHeader("X-ID", "v")));
            var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
            assertSame("土耳其语 Locale 与非 UTC 默认时区", sdk,
                    genUrl(gen, "GET", BUCKET, "a.txt", ONE_HOUR, sdk, o -> o.header("X-ID", "v")));
        } finally {
            Locale.setDefault(oldLocale);
            TimeZone.setDefault(oldTimezone);
        }
    }

    private static void durationCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        Duration[] valid = {
                Duration.ofSeconds(1), Duration.ofSeconds(1).plusMillis(500),
                Duration.ofSeconds(1).plusNanos(999_999_999),
                Duration.ofHours(1), Duration.ofDays(7).minusNanos(1), Duration.ofDays(7)
        };
        for (Duration d : valid) {
            String sdk = sdkGet(ENDPOINT, REGION, BUCKET, "a.txt", d, null);
            assertSame("duration=" + d, sdk, genUrl(gen, "GET", BUCKET, "a.txt", d, sdk, null));
        }
        Duration[] invalid = {
                Duration.ofMillis(500), Duration.ZERO, Duration.ofSeconds(-1),
                Duration.ofDays(7).plusNanos(1), Duration.ofDays(8)
        };
        for (Duration d : invalid) {
            checkThrows("SDK 拒绝非法 duration=" + d,
                    () -> sdkGet(ENDPOINT, REGION, BUCKET, "a.txt", d, null));
            checkThrows("生成器拒绝非法 duration=" + d,
                    () -> gen.generateUrl("GET", BUCKET, "a.txt", d, FIXED_TIME, null));
        }
    }

    private static void dateAndKeyCacheCases() {
        Instant day1 = Instant.parse("2026-12-18T00:00:00Z");
        Instant day2 = Instant.parse("2026-12-19T00:00:00Z");
        var cached = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        var fresh = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        String day1Url = cached.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day1, null);
        String day2Url = cached.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day2, null);
        check(day1Url.equals(fresh.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day1, null)),
                "签名密钥缓存首个日期一致");
        check(day2Url.equals(fresh.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day2, null)),
                "签名密钥缓存跨日切换一致");
        check(day1Url.equals(cached.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day1, null)),
                "签名密钥跨日回切一致");

        var amzFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
        Instant[] edges = {
                Instant.parse("0999-12-31T23:59:59Z"), Instant.parse("1000-01-01T00:00:00Z"),
                Instant.parse("9999-12-31T23:59:59Z"), Instant.parse("9999-12-31T23:59:59Z").plusSeconds(1)
        };
        for (Instant instant : edges) {
            String url = fresh.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, instant, null);
            check(amzFormatter.format(instant).equals(queryParams(url).get("X-Amz-Date")),
                    "边界年份时间格式 " + instant);
        }

        var dateFormatter = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
        var random = new Random(20261220L);
        for (int i = 0; i < 100; i++) {
            var instant = LocalDateTime.of(1000 + random.nextInt(9000), 1 + random.nextInt(12), 1 + random.nextInt(28),
                    random.nextInt(24), random.nextInt(60), random.nextInt(60)).toInstant(ZoneOffset.UTC);
            var params = queryParams(fresh.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, instant, null));
            check(amzFormatter.format(instant).equals(params.get("X-Amz-Date")), "随机日期时间格式 " + instant);
            check(params.get("X-Amz-Credential").startsWith(AK + "%2F" + dateFormatter.format(instant) + "%2F"),
                    "随机日期凭证范围 " + instant);
        }

        int threads = 8;
        int loops = 500;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        var cold = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        String expectedDay1 = fresh.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, day1, null);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < loops; i++) {
                            Instant instant = (i & 1) == 0 ? day1 : day2;
                            String expected = instant.equals(day1) ? expectedDay1 : day2Url;
                            if (!expected.equals(cold.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, instant, null))) {
                                throw new AssertionError("冷缓存并发结果不一致");
                            }
                        }
                    } catch (Throwable e) {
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
                    throw new AssertionError("FAILED: 签名密钥缓存并发异常", e.getCause());
                } catch (Exception e) {
                    pool.shutdownNow();
                    throw new AssertionError("FAILED: 签名密钥缓存并发超时", e);
                }
            }
        }
        check(true, "冷缓存并发切换日期一致");
    }

    @SuppressWarnings("ConstantConditions")
    private static void invalidInputCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        checkThrows("SDK 拒绝空 bucket", () -> sdkGet(ENDPOINT, REGION, "", "a.txt", ONE_HOUR, null));
        checkThrows("生成器拒绝空 bucket", () -> gen.generateUrl("GET", "", "a.txt", ONE_HOUR, FIXED_TIME, null));
        checkThrows("生成器拒绝 null bucket", () -> gen.generateUrl("GET", null, "a.txt", ONE_HOUR, FIXED_TIME, null));
        checkThrows("SDK 拒绝空 key", () -> sdkGet(ENDPOINT, REGION, BUCKET, "", ONE_HOUR, null));
        checkThrows("生成器拒绝空 key", () -> gen.generateUrl("GET", BUCKET, "", ONE_HOUR, FIXED_TIME, null));
        checkThrows("生成器拒绝 null key", () -> gen.generateUrl("GET", BUCKET, null, ONE_HOUR, FIXED_TIME, null));
        checkThrows("生成器拒绝非法协议", () -> new S3PresignedUrlGenerator("ftp://example.com", AK, SK, REGION, null));
        checkThrows("生成器拒绝缺少协议", () -> new S3PresignedUrlGenerator("example.com", AK, SK, REGION, null));
        checkThrows("生成器拒绝空 region", () -> new S3PresignedUrlGenerator(ENDPOINT, AK, SK, "", null));
        checkThrows("生成器拒绝空白 region", () -> new S3PresignedUrlGenerator(ENDPOINT, AK, SK, "  ", null));
        checkThrows("生成器拒绝 null region", () -> new S3PresignedUrlGenerator(ENDPOINT, AK, SK, null, null));
        checkThrows("生成器拒绝 null endpoint", () -> new S3PresignedUrlGenerator(null, AK, SK, REGION, null));
        checkThrows("生成器拒绝空 endpoint", () -> new S3PresignedUrlGenerator("", AK, SK, REGION, null));
        checkThrows("SDK 拒绝 null duration", () -> sdkGet(ENDPOINT, REGION, BUCKET, "a.txt", null, null));
        checkThrows("生成器拒绝 null duration",
                () -> gen.generateUrl("GET", BUCKET, "a.txt", null, FIXED_TIME, null));
        checkThrows("生成器公开上传拒绝 null bucket",
                () -> gen.generatePresignedUploadUrl(null, "a.txt", ONE_HOUR));
        checkThrows("生成器公开上传拒绝 null key",
                () -> gen.generatePresignedUploadUrl(BUCKET, null, ONE_HOUR));
        check(gen.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, FIXED_TIME, null).startsWith("https://"),
                "合法调用正常工作");
    }

    private static void concurrencyCases() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        Consumer<S3PresignedUrlGenerator.Options> customizer = o -> o
                .header("Content-Type", "text/plain")
                .queryParam("response-content-type", "text/plain");
        String expected = gen.generateUrl("GET", BUCKET, "目录/file name.txt", ONE_HOUR, FIXED_TIME, customizer);
        int threads = 8;
        int loops = 2_000;
        AtomicInteger errors = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < loops; i++) {
                            String url = gen.generateUrl("GET", BUCKET, "目录/file name.txt", ONE_HOUR, FIXED_TIME, customizer);
                            if (!expected.equals(url)) {
                                throw new AssertionError("并发结果不一致");
                            }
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
        check(errors.get() == 0, "并发生成 URL 稳定一致");
    }

    private static void performanceCases() {
        ThreadMXBean tmx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        boolean allocSupported = tmx.isThreadAllocatedMemorySupported();
        if (allocSupported && !tmx.isThreadAllocatedMemoryEnabled()) {
            tmx.setThreadAllocatedMemoryEnabled(true);
        }
        long tid = Thread.currentThread().threadId();
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        Consumer<S3PresignedUrlGenerator.Options> genCustomizer = o -> o
                .header("Content-Type", "image/png")
                .queryParam("response-content-type", "image/png");
        UnaryOperator<GetObjectRequest.Builder> sdkCustomizer = b -> b
                .responseContentType("image/png")
                .overrideConfiguration(c -> c.putHeader("Content-Type", "image/png"));

        // 预热
        for (int i = 0; i < 5_000; i++) {
            sink = gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, genCustomizer);
        }
        for (int i = 0; i < 1_000; i++) {
            sink = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, sdkCustomizer);
        }

        Perf genPerf = measure(tmx, tid, allocSupported, 50_000,
                () -> sink = gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, genCustomizer));
        Perf sdkPerf = measure(tmx, tid, allocSupported, 5_000,
                () -> sink = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, sdkCustomizer));
        System.out.printf("  [perf] 生成器: %.1f ns/op, %.0f bytes/op%n", genPerf.nsPerOp(), genPerf.bytesPerOp());
        System.out.printf("  [perf] aws-sdk: %.1f ns/op, %.0f bytes/op%n", sdkPerf.nsPerOp(), sdkPerf.bytesPerOp());
        check(genPerf.nsPerOp() > 0 && genPerf.nsPerOp() < sdkPerf.nsPerOp(), "生成器吞吐优于 aws-sdk");
        check(genPerf.nsPerOp() < 1_000_000, "生成器单次耗时在宽松阈值内");
        if (allocSupported) {
            check(genPerf.bytesPerOp() > 0 && genPerf.bytesPerOp() < sdkPerf.bytesPerOp(), "生成器单次内存分配低于 aws-sdk");
            check(genPerf.bytesPerOp() < 64 * 1024, "生成器单次内存分配在宽松阈值内");
        }

        Perf genPlain = measure(tmx, tid, allocSupported, 50_000,
                () -> sink = gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, null));
        Perf sdkPlain = measure(tmx, tid, allocSupported, 5_000,
                () -> sink = sdkGet(ENDPOINT, REGION, BUCKET, KEY, ONE_HOUR, null));
        System.out.printf("  [perf] 生成器(无定制): %.1f ns/op, %.0f bytes/op%n", genPlain.nsPerOp(), genPlain.bytesPerOp());
        System.out.printf("  [perf] aws-sdk(无定制): %.1f ns/op, %.0f bytes/op%n", sdkPlain.nsPerOp(), sdkPlain.bytesPerOp());
        check(genPlain.nsPerOp() < sdkPlain.nsPerOp(), "无定制下生成器吞吐优于 aws-sdk");
        if (allocSupported) {
            check(genPlain.bytesPerOp() < sdkPlain.bytesPerOp(), "无定制下生成器单次内存分配低于 aws-sdk");
        }
        check(sink != null, "性能测试产生有效结果");
    }

    private static Perf measure(ThreadMXBean tmx, long tid, boolean allocSupported, int iterations, Runnable action) {
        long bytesBefore = allocSupported ? tmx.getThreadAllocatedBytes(tid) : 0;
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            action.run();
        }
        long elapsed = System.nanoTime() - start;
        long bytes = allocSupported ? tmx.getThreadAllocatedBytes(tid) - bytesBefore : 0;
        return new Perf(elapsed / (double) iterations, bytes / (double) iterations);
    }

    private record Perf(double nsPerOp, double bytesPerOp) {
    }

    private static void memoryLeakCases() {
        WeakReference<Object> optionsRef = captureOptionsReference();
        awaitCleared(optionsRef, "单次 Options 不被长期持有");
        WeakReference<S3PresignedUrlGenerator> generatorRef = captureGeneratorReference();
        awaitCleared(generatorRef, "生成器实例可被回收");

        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        for (int i = 0; i < 5_000; i++) {
            sink = gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, null);
        }
        long heapBefore = usedHeapAfterGc();
        for (int i = 0; i < 50_000; i++) {
            sink = gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, null);
        }
        long heapAfter = usedHeapAfterGc();
        long growth = heapAfter - heapBefore;
        System.out.printf("  [memory] 50k 次生成后堆增长: %.2f MB%n", growth / 1024.0 / 1024.0);
        check(growth < 16L * 1024 * 1024, "大量生成后无持续堆增长");
    }

    private static WeakReference<Object> captureOptionsReference() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        AtomicReference<WeakReference<Object>> holder = new AtomicReference<>();
        gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, o -> holder.set(new WeakReference<>(o)));
        return holder.get();
    }

    private static WeakReference<S3PresignedUrlGenerator> captureGeneratorReference() {
        var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
        gen.generateUrl("GET", BUCKET, KEY, ONE_HOUR, FIXED_TIME, null);
        return new WeakReference<>(gen);
    }

    private static void awaitCleared(WeakReference<?> ref, String name) {
        for (int i = 0; i < 20 && ref.get() != null; i++) {
            System.gc();
            LockSupport.parkNanos(20_000_000L);
        }
        check(ref.get() == null, name);
    }

    private static long usedHeapAfterGc() {
        System.gc();
        LockSupport.parkNanos(50_000_000L);
        System.gc();
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    private static void infiniteLoopCases() {
        runWithTimeout(() -> {
            var gen = new S3PresignedUrlGenerator(ENDPOINT, AK, SK, REGION, null);
            String bigKey = "a/".repeat(100_000) + "😀.txt";
            String bigHeaderValue = " \t\n".repeat(40_000) + "x  y".repeat(10_000);
            String url = gen.generateUrl("GET", BUCKET, bigKey, ONE_HOUR, FIXED_TIME,
                    o -> o.header("X-Big", bigHeaderValue));
            check(url.length() > 100_000, "超大 key 与超长 header 输入完成");

            String many = gen.generateUrl("GET", BUCKET, "a.txt", ONE_HOUR, FIXED_TIME, o -> {
                for (int i = 0; i < 2_000; i++) {
                    o.header("x-h-" + i, "v " + i);
                    o.queryParam("q" + i, "v " + i);
                }
            });
            check(many.contains("q1999="), "大量 header/query 参数输入完成");

            Random random = new Random(42);
            String valueAlphabet = "abcXYZ019-_.~/?:%+ *#&=\t\n中文😀\uD800";
            String nameAlphabet = "abcXYZ-.";
            for (int i = 0; i < 5_000; i++) {
                String key = randomString(random, valueAlphabet, 1 + random.nextInt(40));
                String bucket = randomString(random, nameAlphabet, 1 + random.nextInt(20));
                String headerName = randomString(random, nameAlphabet, 1 + random.nextInt(10));
                String value = randomString(random, valueAlphabet, random.nextInt(30));
                try {
                    sink = gen.generateUrl("GET", bucket, key, ONE_HOUR, FIXED_TIME,
                            o -> o.header(headerName, value).queryParam("p", value));
                } catch (RuntimeException ignored) {
                }
            }
            check(true, "随机畸形输入 fuzz 完成");
        });
    }

    private static String randomString(Random random, String alphabet, int length) {
        var sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static String genUrl(S3PresignedUrlGenerator gen, String method, String bucket, String key,
                                 Duration duration, String sdkUrl, Consumer<S3PresignedUrlGenerator.Options> customizer) {
        return gen.generateUrl(method, bucket, key, duration, dateFromUrl(sdkUrl), customizer);
    }

    private static S3PresignedService service(String endpoint, String region) {
        return SERVICES.computeIfAbsent(endpoint + "|" + region,
                k -> new S3PresignedService(endpoint, AK, SK, Region.of(region), null));
    }

    @SuppressWarnings("resource")
    private static String sdkGet(String endpoint, String region, String bucket, String key, Duration duration,
                                 UnaryOperator<GetObjectRequest.Builder> customizer) {
        return service(endpoint, region).generatePresignedDownloadUrl(bucket, key, duration, customizer);
    }

    @SuppressWarnings("resource")
    private static S3PresignedUploadUrlInfo sdkPut(String endpoint, String region, String bucket, String key,
                                                    Duration duration,
                                                    UnaryOperator<PutObjectRequest.Builder> customizer,
                                                    String cname) {
        if (cname == null) {
            return service(endpoint, region).generatePresignedUploadUrl(bucket, key, duration, customizer);
        }
        try (var svc = new S3PresignedService(endpoint, AK, SK, Region.of(region), cname)) {
            return svc.generatePresignedUploadUrl(bucket, key, duration, customizer);
        }
    }

    private static Instant dateFromUrl(String url) {
        return LocalDateTime.parse(amzDate(url), AMZ_DATE).toInstant(ZoneOffset.UTC);
    }

    private static String amzDate(String url) {
        String date = queryParams(url).get("X-Amz-Date");
        if (date == null) {
            throw new AssertionError("X-Amz-Date 缺失: " + url);
        }
        return date;
    }

    private static String baseUrl(String url) {
        int index = url.indexOf('?');
        return index < 0 ? url : url.substring(0, index);
    }

    private static Map<String, String> queryParams(String url) {
        Map<String, String> result = new LinkedHashMap<>();
        int index = url.indexOf('?');
        if (index < 0) {
            return result;
        }
        for (String part : url.substring(index + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                result.put(part, "");
            } else {
                result.put(part.substring(0, eq), part.substring(eq + 1));
            }
        }
        return result;
    }

    private static void assertSame(String name, String sdkUrl, String genUrl) {
        if (!sdkUrl.equals(genUrl)) {
            throw new AssertionError("FAILED: " + name + "\n  SDK: " + sdkUrl + "\n  GEN: " + genUrl);
        }
        passed++;
    }

    private static void assertSameSemantics(String name, String sdkUrl, String genUrl) {
        Map<String, String> sdkQuery = queryParams(sdkUrl);
        Map<String, String> genQuery = queryParams(genUrl);
        if (!baseUrl(sdkUrl).equals(baseUrl(genUrl)) || !sdkQuery.equals(genQuery)) {
            throw new AssertionError("FAILED: " + name + "\n  SDK: " + sdkUrl + "\n  GEN: " + genUrl);
        }
        if (!Objects.equals(sdkQuery.get("X-Amz-Signature"), genQuery.get("X-Amz-Signature"))) {
            throw new AssertionError("FAILED (签名不一致): " + name);
        }
        passed++;
    }

    private static void assertPublicSame(String name, Supplier<String> sdkSupplier, Supplier<String> genSupplier) {
        for (int attempt = 0; attempt < 20; attempt++) {
            String sdk = sdkSupplier.get();
            String gen = genSupplier.get();
            if (amzDate(sdk).equals(amzDate(gen))) {
                assertSame(name, sdk, gen);
                return;
            }
            LockSupport.parkNanos(5_000_000L);
        }
        throw new AssertionError("FAILED: 时间窗口无法对齐: " + name);
    }

    private static void checkThrows(String name, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException expected) {
            passed++;
            return;
        }
        throw new AssertionError("FAILED (未抛出异常): " + name);
    }

    private static void runWithTimeout(Runnable action) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                action.run();
            } catch (Throwable e) {
                failure.set(e);
            }
        }, "S3PresignedUrlGeneratorTest-watchdog");
        thread.setDaemon(true);
        thread.start();
        try {
            thread.join(15_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
        if (thread.isAlive()) {
            throw new AssertionError("FAILED (疑似死循环/超时): 畸形输入与超大输入无死循环");
        }
        if (failure.get() != null) {
            throw new AssertionError("FAILED: 畸形输入与超大输入无死循环", failure.get());
        }
    }

    private static void check(boolean ok, String name) {
        if (!ok) {
            throw new AssertionError("FAILED: " + name);
        }
        passed++;
    }

    private static String escape(String s) {
        return s.replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r");
    }

    private static volatile Object sink;
}
