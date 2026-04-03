package com.demo.scheduler;

import com.demo.service.QueueService;
import com.demo.service.TokenService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class QueueScheduler {

    private static final Logger log = LoggerFactory.getLogger(QueueScheduler.class);

    private final QueueService queueService;
    private final TokenService tokenService;
    private final String mode;
    private final int batchSize;
    private final int dripSize;

    private final AtomicLong totalIssued = new AtomicLong(0);

    public QueueScheduler(
            QueueService queueService,
            TokenService tokenService,
            @Value("${queue.scheduler.mode:drip}") String mode,
            @Value("${queue.scheduler.batch-size:175}") int batchSize,
            @Value("${queue.scheduler.drip-size:17}") int dripSize
    ) {
        this.queueService = queueService;
        this.tokenService = tokenService;
        this.mode = mode;
        this.batchSize = batchSize;
        this.dripSize = dripSize;
        log.info("QueueScheduler initialized with mode={}, batchSize={}, dripSize={}", mode, batchSize, dripSize);
    }

    /**
     * Batch 모드: 1초마다 175명에게 토큰 일괄 발급
     * → Thundering Herd 발생 시나리오
     */
    @Scheduled(fixedRateString = "${queue.scheduler.batch-interval-ms:1000}")
    public void batchSchedule() {
        if (!"batch".equals(mode)) return;

        List<String> users = queueService.popFront(batchSize);
        if (users.isEmpty()) return;

        for (String userId : users) {
            tokenService.issue(userId);
        }

        long total = totalIssued.addAndGet(users.size());
        log.info("[BATCH] Issued {} tokens (total: {}, remaining: {})",
                users.size(), total, queueService.getTotalWaiting());
    }

    /**
     * Drip 모드: 100ms마다 17명에게 토큰 분산 발급
     * → Thundering Herd 완화 시나리오
     */
    @Scheduled(fixedRateString = "${queue.scheduler.drip-interval-ms:100}")
    public void dripSchedule() {
        if (!"drip".equals(mode)) return;

        List<String> users = queueService.popFront(dripSize);
        if (users.isEmpty()) return;

        for (String userId : users) {
            tokenService.issue(userId);
        }

        long total = totalIssued.addAndGet(users.size());
        if (total % 100 == 0) {
            log.info("[DRIP] Total issued: {}, remaining: {}",
                    total, queueService.getTotalWaiting());
        }
    }

    public long getTotalIssued() {
        return totalIssued.get();
    }

    public void resetCounter() {
        totalIssued.set(0);
    }
}
