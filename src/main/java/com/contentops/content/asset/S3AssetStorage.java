package com.contentops.content.asset;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

import java.net.URI;
import java.time.Duration;

/**
 * S3 API 구현(MinIO). endpoint 를 비우면 실제 AWS S3 기본 엔드포인트를 쓴다.
 */
@Slf4j
@Profile("api") // 워커는 자산을 다루지 않으므로 MinIO 키 없이도 떠야 한다
@Component
@EnableConfigurationProperties(StorageProperties.class)
public class S3AssetStorage implements AssetStorage, AutoCloseable {

    // MinIO 는 리전 개념이 없지만 SigV4 서명에 리전이 들어가므로 아무 값이나 고정한다(MinIO 기본값과 같은 us-east-1).
    private static final Region REGION = Region.US_EAST_1;

    private final StorageProperties properties;
    private final S3Presigner presigner;
    private final S3Client client;

    public S3AssetStorage(StorageProperties properties) {
        this.properties = properties;
        if (!StringUtils.hasText(properties.accessKey()) || !StringUtils.hasText(properties.secretKey())) {
            throw new IllegalStateException("MINIO_ACCESS_KEY / MINIO_SECRET_KEY 가 비어 있습니다.");
        }
        StaticCredentialsProvider credentials = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        // path-style(http://host:9000/bucket/key): MinIO 로컬은 버킷별 서브도메인(bucket.host) DNS 가 없다.
        S3Configuration pathStyle = S3Configuration.builder().pathStyleAccessEnabled(true).build();

        S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                .region(REGION).credentialsProvider(credentials).serviceConfiguration(pathStyle);
        var clientBuilder = S3Client.builder()
                .region(REGION).credentialsProvider(credentials).serviceConfiguration(pathStyle)
                // SDK 기본 재시도·대기가 길어서, 저장소가 죽었을 때 요청 스레드가 오래 묶이지 않게 상한을 둔다.
                .overrideConfiguration(ClientOverrideConfiguration.builder()
                        .apiCallTimeout(Duration.ofSeconds(5)).build());
        if (StringUtils.hasText(properties.endpoint())) {
            presignerBuilder.endpointOverride(URI.create(properties.endpoint()));
            clientBuilder.endpointOverride(URI.create(properties.endpoint()));
        }
        this.presigner = presignerBuilder.build();
        this.client = clientBuilder.build();
    }

    @Override
    public PresignedUpload presignPut(String key, String contentType, long bytes) {
        // Content-Type·Content-Length 를 서명에 포함한다 → 다른 타입(예: text/html)이나 신고보다 큰 파일을
        // 올리면 서명 불일치로 저장소가 거부한다. "10MB 제한"을 앱이 아니라 저장소가 강제하게 된다.
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(properties.bucket()).key(key).contentType(contentType).contentLength(bytes).build();
        PresignedPutObjectRequest presigned = presigner.presignPutObject(r -> r
                .signatureDuration(Duration.ofMinutes(properties.presignExpiryMinutes()))
                .putObjectRequest(put));
        return new PresignedUpload(presigned.url(), presigned.expiration());
    }

    @Override
    public long objectSize(String key) {
        try {
            return client.headObject(HeadObjectRequest.builder().bucket(properties.bucket()).key(key).build())
                    .contentLength();
        } catch (NoSuchKeyException e) {
            return -1;
        }
    }

    /** 버킷이 없으면 만든다. 저장소가 꺼져 있어도 앱 기동은 막지 않도록 호출 쪽에서 예외를 삼킨다. */
    void ensureBucket() {
        try {
            client.headBucket(r -> r.bucket(properties.bucket()));
        } catch (software.amazon.awssdk.services.s3.model.NoSuchBucketException e) {
            client.createBucket(r -> r.bucket(properties.bucket()));
            log.info("created bucket {}", properties.bucket());
        }
    }

    @Override
    public void close() {
        presigner.close();
        client.close();
    }
}
