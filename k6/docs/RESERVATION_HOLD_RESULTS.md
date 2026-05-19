# Redis 예약 선점 부하 테스트 결과

## 테스트 범위

이 테스트는 같은 좌석에 여러 사용자가 동시에 예약 선점을 시도하는 상황에서 Redis 기반 선점 로직이 정상 동작하는지 확인하기 위한 테스트다.

실행 흐름은 다음과 같다.

1. `setup()`에서 테스트용 좌석 1개를 생성한다.
2. `setup()`에서 `MEMBER_COUNT`만큼 테스트 회원을 생성한다.
3. 각 VU가 warm-up 구간 동안 `GET /api/ping`을 호출한다.
4. 모든 VU가 같은 `fireAt` 시각까지 대기한다.
5. 모든 VU가 같은 좌석에 대해 `POST /api/reservations/hold`를 호출한다.

이 테스트는 예약 선점 API 단독 경합 테스트다. 실제 서비스에서 함께 발생할 수 있는 좌석 조회, 로그인, 예약 조회, 결제, 기타 API 요청은 포함하지 않는다.

현재 k6 스크립트는 세 가지 hold 구현을 선택할 수 있다.

```text
HOLD_IMPL=db           조건부 UPDATE 방식
HOLD_IMPL=redis        Redis SET NX + 조건부 UPDATE 방식
HOLD_IMPL=pessimistic  SELECT FOR UPDATE 기반 비관적 락 방식
```

## 테스트 서버 설정

테스트 당시 주요 서버 설정은 다음과 같다.

```yaml
spring:
  datasource:
    url: jdbc:mariadb://localhost:3306/seatflow
    driver-class-name: org.mariadb.jdbc.Driver
    hikari:
      maximum-pool-size: 50
      minimum-idle: 20

  jpa:
    hibernate:
      ddl-auto: create
    show-sql: true
    properties:
      hibernate:
        format_sql: true

  data:
    redis:
      host: localhost
      port: 6379

server:
  port: 8080
  tomcat:
    threads:
      max: 1000
      min-spare: 150
    accept-count: 6000
    max-connections: 15000
  servlet:
    context-path: /api
```

설정 의미:

- `server.tomcat.threads.max=1000`: 동시에 요청을 처리할 수 있는 Tomcat worker thread 최대 개수.
- `server.tomcat.threads.min-spare=150`: 부하가 들어오기 전에 미리 유지하는 idle worker thread 수.
- `server.tomcat.accept-count=6000`: Tomcat이 즉시 accept하지 못한 연결이 대기할 수 있는 큐 크기.
- `server.tomcat.max-connections=15000`: Tomcat이 동시에 관리할 수 있는 최대 connection 수.
- `spring.datasource.hikari.maximum-pool-size=50`: 단일 WAS에서 사용할 수 있는 최대 DB connection 수.
- `spring.datasource.hikari.minimum-idle=20`: 미리 유지할 idle DB connection 수.

주의할 점:

- `show-sql=true`는 부하 테스트 시 콘솔 IO 비용을 만들 수 있다. 성능 측정용으로는 `false`가 더 적절하다.
- `ddl-auto=create`는 서버 재시작 시 DB schema와 데이터가 초기화된다. Redis key가 TTL 동안 남아 있으면 새로 생성된 seat id와 Redis hold key가 충돌할 수 있으므로, Redis 테스트 전 `FLUSHDB` 또는 TTL 만료 확인이 필요하다.
- 이 설정은 단일 WAS 기준이다. 같은 서버에 WAS를 여러 개 띄우면 Hikari pool도 인스턴스 수만큼 증가하므로 각 WAS의 `maximum-pool-size`를 줄여야 한다.

## 구현 방식 요약

Redis 예약 선점 API는 Redis를 1차 동시성 제어 수단으로 사용한다.

```java
redisTemplate.opsForValue()
        .setIfAbsent(holdKey, String.valueOf(memberId), HOLD_TTL);
```

이 로직은 Redis의 `SET NX` 방식과 같다. 해당 좌석의 hold key를 가장 먼저 생성한 요청 1개만 통과하고, 나머지 요청은 `Schedule seat is not available.` 응답으로 빠르게 실패한다.

Redis 선점에 성공한 요청만 DB 상태 변경을 시도한다. DB에서는 조건부 update를 사용한다.

```java
update Seat s
set s.status = :holdStatus
where s.id = :id
and s.scheduleId = :scheduleId
and s.status = :availableStatus
```

이 쿼리는 JPA 비관적 락이 아니다. `AVAILABLE` 상태일 때만 `HOLD`로 변경하는 원자적 조건부 update다. update 결과 건수가 `1`이면 선점 성공, `0`이면 이미 다른 요청이 상태를 변경한 것으로 판단한다.

즉 현재 Redis 선점 경로는 두 단계로 보호된다.

1. Redis `SET NX`로 한 요청만 통과시킨다.
2. DB 조건부 `UPDATE`로 좌석 상태가 아직 `AVAILABLE`일 때만 `HOLD`로 변경한다.

이 hold 경로에 별도 비관적 락을 추가해도 정합성 이득은 거의 없고, `SELECT ... FOR UPDATE`와 같은 대기 경로가 추가되어 지연 시간이 늘어날 가능성이 크다.

비관적 락 비교용 endpoint도 별도로 추가되어 있다. 이 경로는 Redis를 사용하지 않고, 좌석 row를 `findByIdForUpdate()`로 조회한 뒤 상태를 확인하고 `HOLD`로 변경한다. 같은 좌석에 많은 요청이 몰리면 실패할 요청들도 row lock 대기열에 들어갈 수 있으므로, 조건부 UPDATE 방식보다 느려질 가능성이 있다.

## 주요 k6 지표 해석

- `hold_success`: 예약 선점 성공 수. 기대값은 `1`.
- `hold_conflict`: 이미 선점된 좌석에 대한 기대 충돌 수. 기대값은 `VUS - 1`.
- `hold_unexpected`: 비즈니스 기준 비정상 hold 실패율. 기대값은 `0`.
- `warm_up_unexpected`: warm-up ping 비정상 실패율. 기대값은 `0`.
- `http_req_failed`: HTTP 상태 코드 기준 실패율. 이 테스트에서는 기대한 `409 Conflict`도 실패로 집계되므로 핵심 판단 지표로 보지 않는다.
- `http_req_duration{name:hold_same_seat}`: hold API 응답 시간. 현재 threshold는 `p(95)<1000ms`로 설정되어 있다.

## 관측 결과

현재 로컬 테스트 환경에서는 15000 VU까지 안정적인 정합성 결과를 확인했다.

추가로 `START_DELAY_SECONDS=10`, `WARM_UP_SPREAD_SECONDS=10` 조건에서 Redis 경로를 다시 측정한 결과는 다음과 같다.

| VUS | hold_success | hold_conflict | hold_unexpected | warm_up_unexpected | hold p95 | 결과 |
|---:|---:|---:|---:|---:|---:|---|
| 9000 | 1 | 8999 | 0 | 0 | 1.23s | `p95<1s` 실패 |
| 12000 | 1 | 11999 | 0 | 0 | 1.63s | `p95<1s` 실패 |
| 15000 | 1 | 14998 | 0 | 0 | 2.24s | 1개 iteration interrupted |

두 테스트 모두 정합성은 정상이다.

```text
hold_success = 1
hold_conflict = VUS - 1
hold_unexpected = 0
warm_up_unexpected = 0
```

다만 `p95<1000ms` 기준은 9000 VU부터 통과하지 못했다.

```text
9000 VU: p95 1.23s
12000 VU: p95 1.63s
15000 VU: p95 2.24s
```

Redis `SET NX`로 패자 요청은 DB까지 가지 않고 빠르게 실패하지만, 모든 HTTP 요청은 여전히 Tomcat worker thread와 connection 처리 경로를 거친다. 따라서 VUS가 커지면 Redis 자체보다 WAS 입구 대기, worker thread 대기, 응답 반환 대기가 p95에 반영된다.

15000 VU run에서는 `14999/15000` iterations만 완료되고 1개 iteration이 interrupted 되었다.

```text
iterations: 14999
hold_success: 1
hold_conflict: 14998
hold_unexpected: 0
warm_up_unexpected: 0
http_req_duration{name:hold_same_seat} p95: 2.24s
```

비즈니스 기준 비정상 실패는 없었지만, 1개 VU가 maxDuration/gracefulStop 경계에서 완료되지 않았으므로 정확한 15000개 완료 run으로 보려면 `DURATION=60s` 이상으로 재실행하는 것이 적절하다.

대표적인 15000 VU 결과는 다음과 같다.

```text
hold_success: 1
hold_conflict: 14999
hold_unexpected: 0
warm_up_unexpected: 0
checks_failed: 0
http_req_duration{name:hold_same_seat} p95: 약 2.1s ~ 2.4s
```

해석:

- 정합성 검증은 통과했다.
- 같은 좌석에 대해 정확히 1명만 선점에 성공했다.
- 나머지 요청은 기대한 `409 Conflict`로 실패했다.
- 비즈니스 기준 비정상 hold 실패는 없었다.
- 15000 VU 기준으로는 `p95<1000ms` 성능 threshold는 통과하지 못했다.

JVM이 warm-up된 상태의 7000 VU 테스트에서는 `p95`가 1초 미만으로 관측되었다. 첫 실행이나 cold 상태에서는 JVM JIT, DB connection pool, Redis connection, OS socket 경로가 아직 충분히 준비되지 않아 더 느리게 나올 수 있다.

## 9000 VU 기준 구현 방식 비교

동일한 9000 VU 구간에서 관측한 결과는 다음과 같다.

| 구현 방식 | HOLD_IMPL | hold_success | hold_conflict | hold_unexpected | warm_up_unexpected | hold p95 |
|---|---|---:|---:|---:|---:|---:|
| Redis SET NX + 조건부 UPDATE | `redis` | 1 | 8999 | 0 | 0 | 1.23s |
| 조건부 UPDATE | `db` | 1 | 8999 | 0 | 0 | 4.38s |
| 비관적 락 | `pessimistic` | 1 | 8999 | 0 | 0 | 5.95s |

세 방식 모두 정합성은 유지했다.

하지만 응답 시간은 Redis 방식이 가장 낮게 나왔다.

```text
Redis: 1.23s
조건부 UPDATE: 4.38s
비관적 락: 5.95s
```

차이가 나는 이유는 요청이 DB까지 도달하는 범위가 다르기 때문이다.

```text
Redis:
모든 요청 -> Redis SET NX
1개 요청만 DB update
나머지는 Redis에서 409 반환

조건부 UPDATE:
모든 요청 -> DB UPDATE 시도
1개 요청만 update count = 1
나머지는 update count = 0

비관적 락:
모든 요청 -> SELECT FOR UPDATE 대기 가능
실패할 요청도 row lock 대기 후 409 반환
```

따라서 같은 좌석에 수천 명 이상이 동시에 접근하는 선점 경합 상황에서는 Redis 방식이 DB 부하와 응답 시간 측면에서 가장 유리하게 관측되었다.

## 로컬 테스트 환경 한계

현재 Windows localhost 단일 k6 실행 환경에서는 16000 VU 이상 결과를 서버 성능 지표로 신뢰하기 어렵다.

관측 패턴은 다음과 같다.

```text
15000 VU: 정합성 안정
16000 VU: warm-up/hold 비정상 실패 약 1000건
18000 VU: warm-up/hold 비정상 실패 약 3000건
20000 VU: warm-up/hold 비정상 실패 약 5000건
```

고부하 구간에서는 다음과 같은 소켓 계층 에러가 발생했다.

```text
bind: An operation on a socket could not be performed because the system lacked sufficient buffer space or because a queue was full.
connectex: Only one usage of each socket address (protocol/network address/port) is normally permitted.
EOF
```

이 에러들은 Redis 선점 정합성 문제가 아니라 k6를 실행하는 로컬 Windows 환경의 socket, buffer, port 자원 압박으로 해석하는 것이 적절하다.

## 결론

현재 단일 WAS Redis 예약 선점 테스트 결과는 다음과 같이 정리할 수 있다.

```text
정합성 목표: 15000 VU까지 통과
7000 VU warm 상태 응답 시간: p95 1초 미만 관측
15000 VU warm 상태 응답 시간: p95 약 2.1s ~ 2.4s
16000 VU 이상: 현재 로컬 Windows 단일 k6 환경 한계로 성능 지표에서 제외
```

따라서 이 결과는 Redis 기반 예약 선점 API 단독 경합 테스트 결과로 해석해야 한다. 실제 운영 성능을 판단하려면 좌석 조회, 로그인, 예약 조회, 결제 등 다른 API가 함께 발생하는 혼합 테스트가 추가로 필요하다.

15000명 이상의 동시 요청을 더 정확히 검증하려면 Linux 기반 부하 생성기, 분산 k6, Nginx + 다중 WAS 구성, 또는 운영 환경에 가까운 서버 환경에서 재측정해야 한다.

## 재실행 명령

15000 VU 기준 테스트 명령:

```powershell
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=15000 -e VUS=15000 -e START_DELAY_SECONDS=30 -e WARM_UP_SPREAD_SECONDS=30 -e SETUP_TIMEOUT=5m -e DURATION=60s .\k6\reservation-hold-contention.js
```

조건부 UPDATE 방식 비교 명령:

```powershell
k6 run -e HOLD_IMPL=db -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

비관적 락 방식 비교 명령:

```powershell
k6 run -e HOLD_IMPL=pessimistic -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```
