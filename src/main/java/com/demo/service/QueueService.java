package com.demo.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
public class QueueService {

    private static final String QUEUE_KEY = "waiting-queue";

    private final StringRedisTemplate redis;

    public QueueService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * 대기열 진입. ZADD NX로 중복 진입 방지.
     * @return true if newly added, false if already in queue
     */
    public boolean enter(String userId) {
        double score = System.currentTimeMillis();
        Boolean added = redis.opsForZSet().addIfAbsent(QUEUE_KEY, userId, score);
        return Boolean.TRUE.equals(added);
    }

    /**
     * 현재 순번 조회 (0-based). null이면 대기열에 없음.
     */
    public Long getPosition(String userId) {
        return redis.opsForZSet().rank(QUEUE_KEY, userId);
    }

    /**
     * 전체 대기 인원
     */
    public long getTotalWaiting() {
        Long size = redis.opsForZSet().size(QUEUE_KEY);
        return size != null ? size : 0;
    }

    /**
     * 대기열 앞에서 N명 꺼내기 (ZPOPMIN)
     */
    public List<String> popFront(int count) {
        Set<TypedTuple<String>> popped = redis.opsForZSet().popMin(QUEUE_KEY, count);
        if (popped == null || popped.isEmpty()) {
            return List.of();
        }
        return popped.stream()
                .map(TypedTuple::getValue)
                .toList();
    }

    /**
     * 대기열 초기화 (테스트용)
     */
    public void clear() {
        redis.delete(QUEUE_KEY);
    }
}
