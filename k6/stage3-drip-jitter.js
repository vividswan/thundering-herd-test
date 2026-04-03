/**
 * Stage 3: 대기열 + Drip 모드 (100ms마다 17명 분산 발급 + Jitter)
 *
 * Stage 2와 동일한 흐름이지만, 토큰이 100ms 간격으로 17명씩 분산 발급된다.
 * 주문 API 호출이 시간축에서 고르게 분산되어 평탄한 처리량 그래프를 관찰한다.
 *
 * 사전 조건: application.yml에서 queue.scheduler.mode=drip 으로 설정
 * 실행: k6 run k6/stage3-drip-jitter.js
 */
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

const orderDuration = new Trend('order_duration', true);
const waitTime = new Trend('queue_wait_time', true);
const errorRate = new Rate('error_rate');
const orderSuccess = new Counter('order_success');
const orderFailed = new Counter('order_failed');

export const options = {
    scenarios: {
        queue_users: {
            executor: 'ramping-vus',
            startVUs: 0,
            stages: [
                { duration: '5s', target: 300 },
                { duration: '20s', target: 1000 },
                { duration: '10s', target: 1000 },
                { duration: '5s', target: 0 },
            ],
        },
    },
    thresholds: {
        order_duration: ['p(95)<1500'],
        error_rate: ['rate<0.1'],
    },
};

export default function () {
    const userId = `user-${__VU}-${__ITER}`;
    const startTime = Date.now();

    // Step 1: 대기열 진입
    const enterRes = http.post(
        `http://localhost:8080/queue/enter?userId=${userId}`
    );
    if (enterRes.status !== 200) {
        errorRate.add(true);
        return;
    }

    // Step 2: 토큰 발급될 때까지 폴링
    let token = null;
    let pollCount = 0;
    const maxPolls = 300;

    while (token === null && pollCount < maxPolls) {
        sleep(0.2);
        pollCount++;

        const posRes = http.get(
            `http://localhost:8080/queue/position?userId=${userId}`
        );

        if (posRes.status === 200) {
            const body = JSON.parse(posRes.body);
            if (body.status === 'READY' && body.token) {
                token = body.token;
                break;
            }
        }
    }

    if (token === null) {
        errorRate.add(true);
        orderFailed.add(1);
        return;
    }

    const waited = Date.now() - startTime;
    waitTime.add(waited);

    // Step 3: Jitter - 토큰 받은 후 랜덤 딜레이 (0-2초)
    const jitter = Math.random() * 2;
    sleep(jitter);

    // Step 4: 토큰으로 주문
    const orderRes = http.post(
        `http://localhost:8080/order?userId=${userId}`
    );

    orderDuration.add(orderRes.timings.duration);
    errorRate.add(orderRes.status !== 200);

    if (orderRes.status === 200) {
        orderSuccess.add(1);
    } else {
        orderFailed.add(1);
    }

    check(orderRes, {
        'order status is 200': (r) => r.status === 200,
        'order response time < 500ms': (r) => r.timings.duration < 500,
    });
}
