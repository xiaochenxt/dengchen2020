package io.github.dengchen2020.core.utils.s3;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.time.Duration;
import java.util.function.UnaryOperator;

/**
 * S3预签名服务
 * @author xiaochen
 * @since 2026/12/17
 */
@NullMarked
public class S3PresignedService implements AutoCloseable {

    private final S3Presigner s3Presigner;
    private final @Nullable String apiEndpointCname;

    public S3Presigner getS3Presigner() {
        return s3Presigner;
    }

    public @Nullable String getApiEndpointCname() {
        return apiEndpointCname;
    }

    /**
     * @param apiEndpoint 例如：<a href="https://s3.regru.cloud">api端点</a>
     * @param accessKeyId 密钥id
     * @param secretKey 密钥
     * @param region 地域
     * @param apiEndpointCname 访问域名（CNAME），配置了CDN时填写CDN完整域名；必须包含协议，如 {@code https://cdn.example.com}，可带端口，仅使用协议与域名部分，路径及结尾斜杠忽略；为 null 时访问地址使用端点域名
     */
    public S3PresignedService(String apiEndpoint, String accessKeyId, String secretKey, Region region,@Nullable String apiEndpointCname) {
        this(apiEndpoint, StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKeyId, secretKey)), region, apiEndpointCname);
    }

    /**
     * @param apiEndpoint 例如：<a href="https://s3.regru.cloud">api端点</a>
     * @param credentialsProvider 凭证提供者
     * @param region 地域
     * @param apiEndpointCname 访问域名（CNAME），配置了CDN时填写CDN完整域名；必须包含协议，如 {@code https://cdn.example.com}，可带端口，仅使用协议与域名部分，路径及结尾斜杠忽略；为 null 时访问地址使用端点域名
     */
    public S3PresignedService(String apiEndpoint, AwsCredentialsProvider credentialsProvider, Region region,@Nullable String apiEndpointCname) {
        this.apiEndpointCname = apiEndpointCname;
        var endpoint = URI.create(apiEndpoint);
        var s3PresignerBuilder = S3Presigner.builder()
                .credentialsProvider(credentialsProvider)
                .endpointOverride(endpoint)
                .region(region);
        this.s3Presigner = s3PresignerBuilder.build();
    }

    /**
     * 生成预签名上传url
     * @param bucketName 存储桶名称
     * @param key 文件名（严禁带有?参数，可能导致无权限，一定要的话，可在获得链接后拼接）
     * @param duration 签名有效期
     * @return 预签名上传链接
     */
    public S3PresignedUploadUrlInfo generatePresignedUploadUrl(String bucketName, String key, Duration duration) {
        return generatePresignedUploadUrl(bucketName, key, duration, null);
    }

    /**
     * 生成预签名上传url
     * @param bucketName 存储桶名称
     * @param key 文件名（严禁带有?参数，可能导致无权限，一定要的话，可在获得链接后拼接）
     * @param duration 签名有效期
     * @param requestCustomizer 请求定制配置
     * @return 预签名上传链接
     */
    public S3PresignedUploadUrlInfo generatePresignedUploadUrl(String bucketName, String key, Duration duration,@Nullable UnaryOperator<PutObjectRequest.Builder> requestCustomizer) {
        var putObjectRequestBuilder = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(key);
        PutObjectRequest putObjectRequest;
        if (requestCustomizer != null) {
            putObjectRequest = requestCustomizer.apply(putObjectRequestBuilder).build();
        } else {
            putObjectRequest = putObjectRequestBuilder.build();
        }
        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(duration)
                .putObjectRequest(putObjectRequest)
                .build();
        var request = s3Presigner.presignPutObject(presignRequest);
        var url = request.url();
        String accessUrl;
        if (apiEndpointCname == null) {
            accessUrl = url.getProtocol() + "://" + url.getAuthority() + url.getPath();
        } else {
            var cname = URI.create(apiEndpointCname);
            accessUrl = cname.getScheme() + "://" + cname.getAuthority() + url.getPath();
        }
        return new S3PresignedUploadUrlInfo(accessUrl, url.toString());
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
    public String generatePresignedDownloadUrl(String bucketName, String key, Duration duration,@Nullable UnaryOperator<GetObjectRequest.Builder> requestCustomizer) {
        var getObjectRequestBuilder = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(key);
        GetObjectRequest getObjectRequest;
        if (requestCustomizer != null) {
            getObjectRequest = requestCustomizer.apply(getObjectRequestBuilder).build();
        } else {
            getObjectRequest = getObjectRequestBuilder.build();
        }
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(duration)
                .getObjectRequest(getObjectRequest)
                .build();
        var request = s3Presigner.presignGetObject(presignRequest);
        return request.url().toString();
    }

    @Override
    public void close() {
        s3Presigner.close();
    }

}
