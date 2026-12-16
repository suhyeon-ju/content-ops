package com.contentops.content.asset;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * api 기동 시 버킷을 준비한다. MinIO 가 꺼져 있으면 경고만 남기고 기동은 계속한다 —
 * 자산 업로드 하나 때문에 콘텐츠·검수 API 전체가 못 뜨는 것보다 낫다(업로드는 그때 실패한다).
 */
@Slf4j
@Profile("api")
@Component
@RequiredArgsConstructor
public class BucketInitializer implements ApplicationRunner {

    private final S3AssetStorage storage;

    @Override
    public void run(ApplicationArguments args) {
        try {
            storage.ensureBucket();
        } catch (RuntimeException e) {
            log.warn("asset bucket check failed (MinIO 미기동?): {}", e.getClass().getSimpleName());
        }
    }
}
