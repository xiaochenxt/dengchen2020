package io.github.dengchen2020.core.utils.s3;

import io.github.dengchen2020.core.utils.digest.DigestUtils;
import io.github.dengchen2020.core.utils.sign.HMACUtils;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

/**
 * S3预签名URL生成器（SigV4，虚拟主机/路径风格），纯java的轻量级高性能实现，为只使用预签名无需依赖S3重依赖的场景提供
 * @author xiaochen
 * @since 2026/12/18
 */
public final class S3PresignedUrlGenerator {

    private static final String ALGORITHM = "AWS4-HMAC-SHA256";
    private static final String UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD";
    private static final Duration MIN_EXPIRES = Duration.ofSeconds(1);
    private static final Duration MAX_EXPIRES = Duration.ofDays(7);
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DATE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
    private static final HexFormat HEX = HexFormat.of();
    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();
    private static final Set<String> IGNORED_HEADERS =
            Set.of("connection", "expect", "transfer-encoding", "user-agent", "x-amzn-trace-id", "x-forwarded-for",
                    "x-amz-content-sha256");

    /**
     * 文件访问域名（CNAME）
     */
    private final @Nullable String accessCname;
    /**
     * 端点协议
     */
    private final String scheme;
    /**
     * 端点主机（含非默认端口）
     */
    private final String hostHeader;
    /**
     * 端点路径前缀（不含查询参数）
     */
    private final String basePath;
    /**
     * 端点主机是否为 IP 地址
     */
    private final boolean ipEndpoint;
    /**
     * 密钥id
     */
    private final String accessKeyId;
    /**
     * 签名密钥前缀字节（AWS4 + secretKey）
     */
    private final byte[] signingSecret;
    /**
     * 地域
     */
    private final String region;
    /**
     * 按 UTC 日期缓存的派生签名密钥
     */
    private volatile SigningKeyCache signingKeyCache;

    /**
     * @param apiEndpoint 例如：<a href="https://s3.regru.cloud">https://s3.regru.cloud</a>
     * @param accessKeyId 密钥id
     * @param secretKey 密钥
     * @param region 地域
     * @param apiEndpointCname 访问域名（CNAME），配置了CDN时填写CDN完整域名；必须包含协议，如 {@code https://cdn.example.com}，可带端口，仅使用协议与域名部分，路径及结尾斜杠忽略；为 null 时访问地址使用端点域名
     */
    public S3PresignedUrlGenerator(String apiEndpoint, String accessKeyId, String secretKey,
                                   String region, @Nullable String apiEndpointCname) {
        var uri = URI.create(apiEndpoint);
        var rawScheme = uri.getScheme();
        var host = uri.getHost();
        if (rawScheme == null || host == null) throw new IllegalArgumentException("Invalid apiEndpoint: " + apiEndpoint);
        var scheme = rawScheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) throw new IllegalArgumentException("Protocol must be 'http' or 'https', but was " + rawScheme);
        if (region == null || region.isBlank()) throw new IllegalArgumentException("region must not be blank or empty.");
        this.accessCname = apiEndpointCname;
        this.scheme = scheme;
        var port = uri.getPort();
        this.hostHeader = host + (port != -1 && port != ("http".equals(scheme) ? 80 : 443) ? ":" + port : "");
        var rawPath = uri.getRawPath();
        this.basePath = rawPath != null ? rawPath : "";
        this.ipEndpoint = isIpAddress(host, true);
        this.accessKeyId = accessKeyId.trim();
        this.signingSecret = ("AWS4" + secretKey.trim()).getBytes(StandardCharsets.UTF_8);
        this.region = "aws-global".equals(region) ? "us-east-1" : region;
    }

    /**
     * 生成预签名上传url
     * @param bucketName 存储桶名称
     * @param key 文件名（严禁带有?参数）
     * @param duration 签名有效期
     * @return 预签名上传链接
     */
    public S3PresignedUploadUrlInfo generatePresignedUploadUrl(String bucketName, String key, Duration duration) {
        return generatePresignedUploadUrl(bucketName, key, duration, null);
    }

    /**
     * 生成预签名上传url
     * @param bucketName 存储桶名称
     * @param key 文件名（严禁带有?参数）
     * @param duration 签名有效期
     * @param requestCustomizer 请求定制配置
     * @return 预签名上传链接
     */
    public S3PresignedUploadUrlInfo generatePresignedUploadUrl(String bucketName, String key, Duration duration,
                                                               @Nullable Consumer<Options> requestCustomizer) {
        var uploadUrl = generateUrl("PUT", bucketName, key, duration, Instant.now(), requestCustomizer);
        return new S3PresignedUploadUrlInfo(accessUrl(bucketName, key), uploadUrl);
    }

    /**
     * 生成预签名下载url
     * @param bucketName 存储桶名称
     * @param key 文件名
     * @param duration 签名有效期
     * @return 预签名下载链接
     */
    public String generatePresignedDownloadUrl(String bucketName, String key, Duration duration) {
        return generatePresignedDownloadUrl(bucketName, key, duration, null);
    }

    /**
     * 生成预签名下载url
     * @param bucketName 存储桶名称
     * @param key 文件名
     * @param duration 签名有效期
     * @param requestCustomizer 请求定制配置
     * @return 预签名下载链接
     */
    public String generatePresignedDownloadUrl(String bucketName, String key, Duration duration,
                                               @Nullable Consumer<Options> requestCustomizer) {
        return generateUrl("GET", bucketName, key, duration, Instant.now(), requestCustomizer);
    }

    String generateUrl(String method, String bucketName, String key, Duration duration, Instant now,
                       @Nullable Consumer<Options> requestCustomizer) {
        if (bucketName == null || bucketName.isEmpty()) throw new IllegalArgumentException("Bucket cannot be empty");
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("Key cannot be empty");
        if (duration.compareTo(MIN_EXPIRES) < 0 || duration.compareTo(MAX_EXPIRES) > 0) throw new IllegalArgumentException("Signature duration must be between 1 second and 7 days");
        Map<String, String> customHeaders = Collections.emptyMap();
        Map<String, String> customQueryParams = Collections.emptyMap();
        if (requestCustomizer != null) {
            var options = new Options();
            requestCustomizer.accept(options);
            customHeaders = options.headers;
            customQueryParams = options.queryParams;
        }
        var utc = LocalDateTime.ofEpochSecond(now.getEpochSecond(), 0, ZoneOffset.UTC);
        var year = utc.getYear();
        String amzDate;
        String date;
        if (year >= 1000 && year <= 9999) {
            var amzChars = new char[16];
            writeDate(utc, amzChars);
            amzChars[8] = 'T';
            writeTwoDigits(utc.getHour(), amzChars, 9);
            writeTwoDigits(utc.getMinute(), amzChars, 11);
            writeTwoDigits(utc.getSecond(), amzChars, 13);
            amzChars[15] = 'Z';
            amzDate = new String(amzChars);
            date = new String(amzChars, 0, 8);
        } else {
            amzDate = AMZ_DATE.format(now);
            date = DATE_STAMP.format(now);
        }
        var scope = date + "/" + region + "/s3/aws4_request";
        var credential = accessKeyId + "/" + scope;
        var expires = duration.getSeconds();
        var virtualHost = !ipEndpoint && (isVirtualHostableBucket(bucketName, false)
                || ("http".equals(scheme) && isVirtualHostableBucket(bucketName, true)));
        var host = virtualHost ? bucketName + "." + hostHeader : hostHeader;
        var canonicalUri = canonicalUri(bucketName, key, virtualHost);

        var headers = new TreeMap<String, String>();
        for (var entry : customHeaders.entrySet()) {
            var lowerName = entry.getKey().toLowerCase(Locale.ROOT);
            if (!IGNORED_HEADERS.contains(lowerName)) headers.put(lowerName, normalizeHeaderValue(entry.getValue()));
        }
        headers.putIfAbsent("host", host);
        var signedHeadersBuilder = new StringBuilder();
        var canonicalHeaders = new StringBuilder(headers.size() * 32);
        for (var entry : headers.entrySet()) {
            if (!signedHeadersBuilder.isEmpty()) signedHeadersBuilder.append(';');
            signedHeadersBuilder.append(entry.getKey());
            canonicalHeaders.append(entry.getKey()).append(':').append(entry.getValue()).append('\n');
        }
        var signedHeaders = signedHeadersBuilder.toString();
        var encodedSignedHeaders = uriEncode(signedHeaders, true);
        var encodedCredential = uriEncode(credential, true);

        var canonicalParams = new TreeMap<String, String>();
        var customQuery = "";
        if (!customQueryParams.isEmpty()) {
            var customQueryBuilder = new StringBuilder();
            for (var entry : customQueryParams.entrySet()) {
                var encodedName = uriEncode(entry.getKey(), true);
                var encodedValue = uriEncode(entry.getValue(), true);
                if (!entry.getKey().isEmpty()) canonicalParams.put(encodedName, encodedValue);
                customQueryBuilder.append(encodedName).append('=').append(encodedValue).append('&');
            }
            customQuery = customQueryBuilder.toString();
        }
        canonicalParams.put("X-Amz-Algorithm", ALGORITHM);
        canonicalParams.put("X-Amz-Credential", encodedCredential);
        canonicalParams.put("X-Amz-Date", amzDate);
        canonicalParams.put("X-Amz-Expires", String.valueOf(expires));
        canonicalParams.put("X-Amz-SignedHeaders", encodedSignedHeaders);
        var canonicalQuery = new StringBuilder(256);
        for (var entry : canonicalParams.entrySet()) {
            if (!canonicalQuery.isEmpty()) canonicalQuery.append('&');
            canonicalQuery.append(entry.getKey()).append('=').append(entry.getValue());
        }

        var canonicalRequest = method + "\n" + canonicalUri + "\n" + canonicalQuery + "\n"
                + canonicalHeaders + "\n" + signedHeaders + "\n" + UNSIGNED_PAYLOAD;
        var stringToSign = ALGORITHM + "\n" + amzDate + "\n" + scope + "\n"
                + HEX.formatHex(DigestUtils.sha256(canonicalRequest));
        var signingKey = signingKey(date);
        var signature = HEX.formatHex(hmac(signingKey, stringToSign));

        return scheme + "://" + host + canonicalUri + "?" + customQuery
                + "X-Amz-Algorithm=" + ALGORITHM
                + "&X-Amz-Date=" + amzDate
                + "&X-Amz-SignedHeaders=" + encodedSignedHeaders
                + "&X-Amz-Credential=" + encodedCredential
                + "&X-Amz-Expires=" + expires
                + "&X-Amz-Signature=" + signature;
    }

    private String accessUrl(String bucketName, String key) {
        var virtualHost = !ipEndpoint && (isVirtualHostableBucket(bucketName, false)
                || ("http".equals(scheme) && isVirtualHostableBucket(bucketName, true)));
        if (accessCname != null) {
            var cname = URI.create(accessCname);
            return cname.getScheme() + "://" + cname.getAuthority() + canonicalUri(bucketName, key, virtualHost);
        }
        var host = virtualHost ? bucketName + "." + hostHeader : hostHeader;
        return scheme + "://" + host + canonicalUri(bucketName, key, virtualHost);
    }

    private String canonicalUri(String bucketName, String key, boolean virtualHost) {
        var path = basePath + (basePath.endsWith("/") ? "" : "/") + uriEncode(key, false);
        if (virtualHost) return path;
        var prefix = basePath.isEmpty() ? "/" : (basePath.startsWith("/") ? "" : "/") + basePath
                + (basePath.endsWith("/") ? "" : "/");
        var remainder = path.substring(basePath.length());
        return prefix + uriEncode(bucketName, true) + "/"
                + (remainder.startsWith("/") ? remainder.substring(1) : remainder);
    }

    private static boolean isVirtualHostableBucket(String bucket, boolean allowDots) {
        var length = bucket.length();
        if (length < 3 || length > 63) return false;
        var firstValid = isLowercaseAlphanumeric(bucket.charAt(0));
        var lastValid = isLowercaseAlphanumeric(bucket.charAt(length - 1));
        if (!firstValid || !lastValid) return false;
        var previous = bucket.charAt(0);
        for (var i = 1; i < length; i++) {
            var c = bucket.charAt(i);
            if (isLowercaseAlphanumeric(c) || (c == '-' && !(allowDots && previous == '.'))
                    || (c == '.' && allowDots && previous != '.' && previous != '-')) {
                previous = c;
            } else {
                return false;
            }
        }
        return !allowDots || !isIpAddress(bucket, false);
    }

    private static boolean isLowercaseAlphanumeric(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    private static boolean isIpAddress(String host, boolean checkRange) {
        if (host.startsWith("[") && host.endsWith("]")) return true;
        var from = 0;
        for (var segment = 0; segment < 4; segment++) {
            var dot = host.indexOf('.', from);
            if (segment == 3) {
                if (dot != -1) return false;
                dot = host.length();
            } else if (dot == -1) {
                return false;
            }
            var length = dot - from;
            if (length < 1 || length > 3) return false;
            if (length > 1 && host.charAt(from) == '0') return false;
            var value = 0;
            for (var i = from; i < dot; i++) {
                var c = host.charAt(i);
                if (c < '0' || c > '9') return false;
                value = value * 10 + (c - '0');
            }
            if (checkRange && length == 3 && value > 255) return false;
            from = dot + 1;
        }
        return true;
    }

    private static void writeDate(LocalDateTime utc, char[] out) {
        writeTwoDigits(utc.getYear() / 100, out, 0);
        writeTwoDigits(utc.getYear() % 100, out, 2);
        writeTwoDigits(utc.getMonthValue(), out, 4);
        writeTwoDigits(utc.getDayOfMonth(), out, 6);
    }

    private static void writeTwoDigits(int value, char[] out, int offset) {
        out[offset] = (char) ('0' + value / 10);
        out[offset + 1] = (char) ('0' + value % 10);
    }

    private static String uriEncode(String value, boolean encodeSlash) {
        var bytes = value.getBytes(StandardCharsets.UTF_8);
        var sb = new StringBuilder(bytes.length + 16);
        for (byte b : bytes) {
            var c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~'
                    || (!encodeSlash && c == '/')) {
                sb.append((char) c);
            } else {
                sb.append('%').append(HEX_DIGITS[c >>> 4]).append(HEX_DIGITS[c & 0x0F]);
            }
        }
        return sb.toString();
    }

    private static String normalizeHeaderValue(String value) {
        var sb = new StringBuilder(value.length());
        var pendingSpace = false;
        for (var i = 0; i < value.length(); i++) {
            var c = value.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\r' || c == '\f') {
                pendingSpace = !sb.isEmpty();
            } else {
                if (pendingSpace) {
                    sb.append(' ');
                    pendingSpace = false;
                }
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private byte[] signingKey(String date) {
        var cached = signingKeyCache;
        if (cached != null && cached.date().equals(date)) return cached.key();
        var key = deriveSigningKey(date);
        signingKeyCache = new SigningKeyCache(date, key);
        return key;
    }

    private byte[] deriveSigningKey(String date) {
        var key = hmac(signingSecret, date);
        return hmac(hmac(hmac(key, region), "s3"), "aws4_request");
    }

    private static byte[] hmac(byte[] key, String data) {
        return HMACUtils.sign(data.getBytes(StandardCharsets.UTF_8), key, HMACUtils.HMAC_SHA256);
    }

    private record SigningKeyCache(String date, byte[] key) {
    }

    /**
     * 预签名附加参数
     */
    public static final class Options {
        /**
         * 参与签名的请求header，实际请求需携带相同header
         */
        private final Map<String, String> headers = new LinkedHashMap<>();
        /**
         * 附加query参数
         */
        private final Map<String, String> queryParams = new LinkedHashMap<>();

        /**
         * 添加参与签名的请求header
         * @param name header名称
         * @param value header值
         * @return 当前配置
         */
        public Options header(String name, String value) {
            headers.put(name, value);
            return this;
        }

        /**
         * 添加query参数
         * @param name 参数名称
         * @param value 参数值
         * @return 当前配置
         */
        public Options queryParam(String name, String value) {
            queryParams.put(name, value);
            return this;
        }
    }
}
