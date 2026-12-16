package com.contentops.content.config;

import com.contentops.content.web.dto.ContentResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

import java.time.Duration;

/**
 * 콘텐츠 상세 캐시(Redis, TTL 60초). 키 = "contentDetail::{id}".
 */
@Configuration
@EnableCaching
@EnableConfigurationProperties(ContentCacheConfig.CacheProperties.class)
public class ContentCacheConfig {

    public static final String CONTENT_DETAIL = "contentDetail";

    /** app.cache.* (CLAUDE.md 7장). */
    @ConfigurationProperties(prefix = "app.cache")
    public record CacheProperties(@DefaultValue("60") long contentTtlSeconds) {
    }

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory,
                                          ObjectMapper objectMapper,
                                          CacheProperties properties) {
        // 타입 정보를 JSON 에 넣는 범용 직렬화(GenericJackson2Json) 대신 DTO 하나로 고정한다.
        // 캐시 값으로 임의 클래스를 역직렬화하지 않으니 Jackson 다형성 역직렬화 취약점 걱정이 없고, redis-cli 로 읽기도 쉽다.
        RedisCacheConfiguration contentDetail = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofSeconds(properties.contentTtlSeconds()))
                .disableCachingNullValues()
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new Jackson2JsonRedisSerializer<>(objectMapper, ContentResponse.class)));

        return RedisCacheManager.builder(connectionFactory)
                .withCacheConfiguration(CONTENT_DETAIL, contentDetail)
                // 설정하지 않은 캐시 이름을 쓰면 TTL 없는 캐시가 몰래 생기는 대신 바로 실패한다.
                .disableCreateOnMissingCache()
                // put/evict 를 DB 커밋 뒤로 미룬다. 커밋 전에 evict 하면 그 사이 다른 요청이
                // 아직 커밋 안 된(=옛) 값을 다시 캐시에 넣어 60초 동안 옛 값이 보일 수 있다.
                .transactionAware()
                .build();
    }
}
