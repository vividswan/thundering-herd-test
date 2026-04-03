/**
 * Stage 1: 대기열 없이 직접 주문 호출
 *
 * 2,000명이 동시에 /order/direct 를 호출한다.
 * DB 커넥션(Semaphore 50개) 한계를 넘어 503 에러가 폭증하는 것을 관찰한다.
 *
 * 실행: k6 run k6/stage1-no-queue.js
 */
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const errorRate = new Rate('error_rate');
const orderDuration = new Trend('order_duration', true);

export const options = {
    scenarios: {
        spike: {
            executor: 'ramping-vus',
            startVUs: 0,
            stages: [
                { duration: '5s', target: 500 },
                { duration: '10s', target: 2000 },
                { duration: '5s', target: 2000 },
                { duration: '5s', target: 0 },
            ],
        },
    },
    thresholds: {
        http_req_duration: ['p(95)<2000'],
        error_rate: ['rate<0.5'],
    },
};

export default function () {
    const userId = `user-${__VU}-${__ITER}`;
    const res = http.post(
        `http://localhost:8080/order/direct?userId=${userId}`
    );

    orderDuration.add(res.timings.duration);
    errorRate.add(res.status !== 200);

    check(res, {
        'status is 200': (r) => r.status === 200,
        'response time < 1s': (r) => r.timings.duration < 1000,
    });

    sleep(0.1);
}
