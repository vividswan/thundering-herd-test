package com.demo.controller;

import com.demo.service.QueueService;
import com.demo.service.TokenService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/queue")
public class QueueController {

    private final QueueService queueService;
    private final TokenService tokenService;
    private final int processingTps;

    public QueueController(
            QueueService queueService,
            TokenService tokenService,
            @Value("${queue.scheduler.batch-size:175}") int processingTps
    ) {
        this.queueService = queueService;
        this.tokenService = tokenService;
        this.processingTps = processingTps;
    }

    @PostMapping("/enter")
    public ResponseEntity<Map<String, Object>> enter(@RequestParam String userId) {
        boolean added = queueService.enter(userId);
        Long position = queueService.getPosition(userId);
        long total = queueService.getTotalWaiting();

        return ResponseEntity.ok(Map.of(
                "added", added,
                "position", position != null ? position : -1,
                "totalWaiting", total,
                "estimatedWaitSeconds", position != null ? (double) position / processingTps : 0
        ));
    }

    @GetMapping("/position")
    public ResponseEntity<Map<String, Object>> position(@RequestParam String userId) {
        Long position = queueService.getPosition(userId);

        // 대기열에 없으면 토큰이 발급되었는지 확인
        if (position == null) {
            String token = tokenService.getToken(userId);
            if (token != null) {
                return ResponseEntity.ok(Map.of(
                        "position", 0,
                        "status", "READY",
                        "token", token
                ));
            }
            return ResponseEntity.ok(Map.of(
                    "position", -1,
                    "status", "NOT_IN_QUEUE"
            ));
        }

        long total = queueService.getTotalWaiting();
        return ResponseEntity.ok(Map.of(
                "position", position,
                "totalWaiting", total,
                "status", "WAITING",
                "estimatedWaitSeconds", (double) position / processingTps
        ));
    }

    /**
     * 대기열 + 토큰 초기화 (테스트 리셋용)
     */
    @PostMapping("/reset")
    public ResponseEntity<String> reset() {
        queueService.clear();
        return ResponseEntity.ok("Queue reset");
    }
}
