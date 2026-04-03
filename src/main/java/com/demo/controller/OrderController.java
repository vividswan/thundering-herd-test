package com.demo.controller;

import com.demo.service.TokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/order")
public class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    private final TokenService tokenService;
    private final long processingTimeMs;
    private final Semaphore concurrencyLimit;
    private final AtomicLong successCount = new AtomicLong(0);
    private final AtomicLong rejectCount = new AtomicLong(0);
    private final AtomicLong totalCount = new AtomicLong(0);

    public OrderController(
            TokenService tokenService,
            @Value("${order.processing-time-ms:200}") long processingTimeMs,
            @Value("${order.max-concurrent:50}") int maxConcurrent
    ) {
        this.tokenService = tokenService;
        this.processingTimeMs = processingTimeMs;
        this.concurrencyLimit = new Semaphore(maxConcurrent);
    }

    /**
     * 토큰 검증 없이 직접 주문 (Stage 1: 대기열 없는 시나리오)
     */
    @PostMapping("/direct")
    public ResponseEntity<Map<String, Object>> orderDirect(@RequestParam String userId) {
        totalCount.incrementAndGet();

        if (!concurrencyLimit.tryAcquire()) {
            long rejected = rejectCount.incrementAndGet();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Server overloaded", "rejected", rejected));
        }

        try {
            Thread.sleep(processingTimeMs);
            long success = successCount.incrementAndGet();
            return ResponseEntity.ok(Map.of(
                    "orderId", "ORD-" + success,
                    "userId", userId,
                    "status", "COMPLETED"
            ));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(500).body(Map.of("error", "Interrupted"));
        } finally {
            concurrencyLimit.release();
        }
    }

    /**
     * 토큰 검증 후 주문 (Stage 2, 3: 대기열 시나리오)
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> order(@RequestParam String userId) {
        totalCount.incrementAndGet();

        if (!tokenService.validate(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "No valid token", "userId", userId));
        }

        if (!concurrencyLimit.tryAcquire()) {
            long rejected = rejectCount.incrementAndGet();
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "Server overloaded", "rejected", rejected));
        }

        try {
            Thread.sleep(processingTimeMs);
            tokenService.consume(userId);
            long success = successCount.incrementAndGet();
            return ResponseEntity.ok(Map.of(
                    "orderId", "ORD-" + success,
                    "userId", userId,
                    "status", "COMPLETED"
            ));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(500).body(Map.of("error", "Interrupted"));
        } finally {
            concurrencyLimit.release();
        }
    }

    /**
     * 현재 통계
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats() {
        return ResponseEntity.ok(Map.of(
                "totalRequests", totalCount.get(),
                "successCount", successCount.get(),
                "rejectCount", rejectCount.get(),
                "availablePermits", concurrencyLimit.availablePermits()
        ));
    }

    /**
     * 통계 리셋
     */
    @PostMapping("/stats/reset")
    public ResponseEntity<String> resetStats() {
        successCount.set(0);
        rejectCount.set(0);
        totalCount.set(0);
        return ResponseEntity.ok("Stats reset");
    }
}
