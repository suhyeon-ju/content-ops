package com.contentops.job.worker;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * worker 프로파일에서만 뜨는 폴러. api 파드는 같은 이미지라도 이 빈이 없어서 job 을 집지 않는다.
 * fixedDelay: 이전 폴링이 끝난 뒤 3초를 쉰다. 한 프로세스 안에서 폴링이 겹치지 않는다(fixedRate 는 겹칠 수 있다).
 * 여러 프로세스(워커 2대) 사이의 중복은 SKIP LOCKED 가 막는다.
 */
@Configuration
@Profile("worker")
@EnableScheduling
@RequiredArgsConstructor
public class JobPoller {

    private final JobProcessor processor;

    @Scheduled(fixedDelayString = "${app.worker.poll-interval-ms:3000}")
    public void poll() {
        processor.pollOnce();
    }
}
