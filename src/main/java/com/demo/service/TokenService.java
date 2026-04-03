package com.demo.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

@Service
public class TokenService {

    private static final String TOKEN_PREFIX = "entry-token:";

    private final StringRedisTemplate redis;
    private final long ttlSeconds;

    public TokenService(
            StringRedisTemplate redis,
            @Value("${queue.token.ttl-seconds:300}") long ttlSeconds
    ) {
        this.redis = redis;
        this.ttlSeconds = ttlSeconds;
    }

    /**
     * 입장 토큰 발급
     */
    public String issue(String userId) {
        String token = UUID.randomUUID().toString();
        redis.opsForValue().set(
                TOKEN_PREFIX + userId,
                token,
                Duration.ofSeconds(ttlSeconds)
        );
        return token;
    }

    /**
     * 토큰 검증. userId에 대한 토큰이 존재하면 true.
     */
    public boolean validate(String userId) {
        return Boolean.TRUE.equals(redis.hasKey(TOKEN_PREFIX + userId));
    }

    /**
     * 토큰 소비 (사용 후 삭제)
     */
    public boolean consume(String userId) {
        return Boolean.TRUE.equals(redis.delete(TOKEN_PREFIX + userId));
    }

    /**
     * 특정 유저의 토큰 조회
     */
    public String getToken(String userId) {
        return redis.opsForValue().get(TOKEN_PREFIX + userId);
    }
}
