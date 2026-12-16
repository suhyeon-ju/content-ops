package com.contentops.auth.jwt;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Redis 키 refresh:{memberId} = 현재 유효한 refresh 토큰의 jti.
 * 토큰 원문 대신 jti 만 저장한다 — Redis 가 유출돼도 토큰을 재구성할 수 없다.
 * 회원당 1개만 유지하므로 새 기기에서 로그인하면 이전 기기의 refresh 는 무효가 된다(단순함을 택한 트레이드오프).
 */
@Component
@RequiredArgsConstructor
public class RefreshTokenStore {

    /**
     * 회전(rotation)을 원자적으로: 저장된 jti 가 내가 가진 jti 와 같을 때만 새 jti 로 바꾼다.
     * GET 후 SET 을 따로 하면 같은 refresh 로 동시에 두 번 재발급하는 경쟁에서 둘 다 성공할 수 있다.
     */
    private static final RedisScript<Long> ROTATE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
                return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final JwtProperties properties;

    public void save(Long memberId, String jti) {
        redis.opsForValue().set(key(memberId), jti, properties.refreshTtl());
    }

    /** @return 회전 성공 여부. false 면 이미 쓰였거나 로그아웃된 refresh 토큰이다. */
    public boolean rotate(Long memberId, String expectedJti, String newJti) {
        Duration ttl = properties.refreshTtl();
        Long result = redis.execute(ROTATE_SCRIPT, List.of(key(memberId)),
                expectedJti, newJti, String.valueOf(ttl.toMillis()));
        return Long.valueOf(1L).equals(result);
    }

    public void delete(Long memberId) {
        redis.delete(key(memberId));
    }

    private static String key(Long memberId) {
        return "refresh:" + memberId;
    }
}
