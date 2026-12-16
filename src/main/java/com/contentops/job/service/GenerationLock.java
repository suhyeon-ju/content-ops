package com.contentops.job.service;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 콘텐츠별 생성 요청 분산 락. lock:content:{contentId}:generate = 요청마다 새 uuid.
 * 성능 장치다: 동시에 들어온 중복 요청을 DB INSERT·트랜잭션 전에 빠르게 돌려보낸다.
 * 정합성은 이 락이 아니라 DB 유니크 제약이 보장한다(TTL 만료 뒤 들어온 요청은 락을 통과할 수 있으므로).
 */
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(GenerationLock.LockProperties.class)
public class GenerationLock {

    /**
     * 값이 내 uuid 일 때만 지운다. GET 후 DEL 을 따로 하면, 그 사이 내 락이 TTL 로 풀리고
     * 다른 요청이 새 락을 잡았을 때 남의 락을 지우게 된다. Lua 는 Redis 에서 한 번에 실행된다.
     */
    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final LockProperties properties;

    /** app.lock.* (CLAUDE.md 7장). */
    @ConfigurationProperties(prefix = "app.lock")
    public record LockProperties(@DefaultValue("10000") long generateTtlMs) {
    }

    /** SET key uuid NX PX ttl. @return 잡았으면 해제에 쓸 토큰, 이미 누가 잡고 있으면 empty. */
    public Optional<String> tryAcquire(Long contentId) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue()
                .setIfAbsent(key(contentId), token, Duration.ofMillis(properties.generateTtlMs()));
        return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
    }

    public void release(Long contentId, String token) {
        redis.execute(RELEASE_SCRIPT, List.of(key(contentId)), token);
    }

    public static String key(Long contentId) {
        return "lock:content:" + contentId + ":generate";
    }
}
