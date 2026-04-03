# Thundering Herd Demo

대기열(Queue)을 도입했는데도 부하 스파이크가 발생하는 **Thundering Herd** 현상을 k6 부하 테스트로 재현하고, 해결 과정을 단계별로 증명하는 프로젝트.

> 관련 글: [blog-thundering-herd.md](../blog-thundering-herd.md)

---

## 핵심 아이디어

대기열은 부하를 **없애는** 것이 아니라 **평탄화(smoothing)** 하는 것이다.

1초마다 175명에게 토큰을 일괄 발급하면, 175명이 동시에 주문 API를 호출하는 Thundering Herd가 발생한다.
발급 간격을 분산(100ms마다 17명)하고 Jitter를 적용하면 부하가 10배 이상 평탄해진다.

---

## 기술 스택

| 구성 요소 | 기술 |
|---|---|
| Application | Spring Boot 3.3.5, Java 17 |
| Queue / Token 저장소 | Redis 7 (Sorted Set + String) |
| 부하 테스트 | Grafana k6 |
| 인프라 | Docker Compose |

---

## 프로젝트 구조

```
thundering-herd-demo/
├── src/main/java/com/demo/
│   ├── DemoApplication.java
│   ├── controller/
│   │   ├── QueueController.java    # 대기열 진입, 순번 조회, 초기화
│   │   └── OrderController.java    # 주문 처리 (직접 호출 / 토큰 기반)
│   ├── service/
│   │   ├── QueueService.java       # Redis Sorted Set 기반 대기열
│   │   └── TokenService.java       # 입장 토큰 발급/검증
│   └── scheduler/
│       └── QueueScheduler.java     # Batch / Drip 모드 스케줄러
├── src/main/resources/
│   └── application.yml             # 스케줄러 모드, 배치 크기 등 설정
├── k6/
│   ├── stage1-no-queue.js          # 대기열 없이 직접 호출
│   ├── stage2-batch-175.js         # Batch 모드 (1초/175명)
│   └── stage3-drip-jitter.js       # Drip 모드 (100ms/17명 + Jitter)
├── docker-compose.yml              # Redis
├── build.gradle
└── settings.gradle
```

---

## 아키텍처

```
┌──────────────┐    POST /queue/enter    ┌─────────────────┐    ZADD NX     ┌───────┐
│  k6 (부하)   │ ──────────────────────> │ QueueController │ ────────────> │       │
│              │    GET /queue/position   │                 │    ZRANK      │       │
│              │ <────────────────────── │                 │ <──────────── │       │
└──────────────┘                         └─────────────────┘               │ Redis │
       │                                                                   │       │
       │         POST /order             ┌─────────────────┐    EXISTS     │       │
       └───────────────────────────────> │ OrderController │ ────────────> │       │
                                         └─────────────────┘               │       │
                                                                           │       │
                                         ┌─────────────────┐  ZPOPMIN     │       │
                                         │  QueueScheduler │ ────────────> │       │
                                         │  (Batch / Drip) │  SET EX      │       │
                                         └─────────────────┘ ────────────> └───────┘
```

---

## 3단계 실험

### 처리량 가설

```
DB 커넥션 풀: 50개
주문 1건 평균 처리 시간: 200ms
이론적 최대 TPS: 50 / 0.2 = 250 TPS
안전 마진 70%: 175 TPS
```

### 시나리오 비교

| 단계 | 시나리오 | 스케줄러 설정 | 기대 결과 |
|---|---|---|---|
| **Stage 1** | 대기열 없이 직접 호출 | `mode=none` | 시스템 과부하, 높은 에러율 |
| **Stage 2** | 대기열 + 1초마다 175명 일괄 발급 | `mode=batch` | 주기적 스파이크 (톱니파형) |
| **Stage 3** | 대기열 + 100ms마다 17명 + Jitter | `mode=drip` | 평탄한 처리량 |

### 실측 결과

| 지표 | Stage 1 | Stage 2 | Stage 3 |
|---|---|---|---|
| **주문 성공률** | 4.09% | 32.36% | **99.65%** |
| **에러율** | 95.91% | 67.63% | **0.34%** |
| **p95 응답 시간** | 187ms | 205ms | **209ms** |
| **처리량 패턴** | 503 폭주 | 톱니파형 | **평탄** |

---

## 실행 방법

### 사전 준비

```bash
# Redis 실행
docker compose up -d

# k6 설치 (macOS)
brew install k6
```

### Stage 1 - 대기열 없음

`application.yml`에서 `queue.scheduler.mode=none` 설정 후:

```bash
./gradlew bootRun

# 다른 터미널
k6 run k6/stage1-no-queue.js
```

### Stage 2 - Batch 모드

앱 종료 후 `queue.scheduler.mode=batch`로 변경:

```bash
# Redis 초기화
curl -X POST http://localhost:8080/queue/reset
curl -X POST http://localhost:8080/order/stats/reset

./gradlew bootRun
k6 run k6/stage2-batch-175.js
```

### Stage 3 - Drip 모드

앱 종료 후 `queue.scheduler.mode=drip`으로 변경:

```bash
# Redis 초기화
curl -X POST http://localhost:8080/queue/reset
curl -X POST http://localhost:8080/order/stats/reset

./gradlew bootRun
k6 run k6/stage3-drip-jitter.js
```

---

## 설정값 (application.yml)

| 설정 | 설명 | 기본값 |
|---|---|---|
| `queue.scheduler.mode` | 스케줄러 모드 (`none` / `batch` / `drip`) | `drip` |
| `queue.scheduler.batch-interval-ms` | Batch 발급 간격 | 1000ms |
| `queue.scheduler.batch-size` | Batch 1회 발급 수 | 175 |
| `queue.scheduler.drip-interval-ms` | Drip 발급 간격 | 100ms |
| `queue.scheduler.drip-size` | Drip 1회 발급 수 | 17 |
| `queue.token.ttl-seconds` | 토큰 만료 시간 | 300초 |
| `order.processing-time-ms` | 주문 처리 시뮬레이션 시간 | 200ms |
| `order.max-concurrent` | 동시 처리 한계 (Semaphore) | 50 |

---

## API

| Method | Endpoint | 설명 |
|---|---|---|
| `POST` | `/queue/enter?userId={id}` | 대기열 진입 |
| `GET` | `/queue/position?userId={id}` | 순번 조회 (토큰 발급 시 `status=READY` 반환) |
| `POST` | `/queue/reset` | 대기열 초기화 |
| `POST` | `/order?userId={id}` | 토큰 기반 주문 |
| `POST` | `/order/direct?userId={id}` | 대기열 없이 직접 주문 |
| `POST` | `/order/stats/reset` | 주문 통계 초기화 |
| `GET` | `/order/stats` | 주문 통계 조회 |
