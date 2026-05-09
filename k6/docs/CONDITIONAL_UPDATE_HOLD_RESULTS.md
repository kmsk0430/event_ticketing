# 조건부 UPDATE 예약 선점 부하 테스트 결과

## 테스트 범위

이 문서는 `HOLD_IMPL=db` 경로의 예약 선점 부하 테스트 결과를 정리한다.

테스트 대상 API:

```text
POST /api/reservations/conditional/hold
```

테스트 명령 형식:

```powershell
k6 run -e HOLD_IMPL=db -e SCENARIO=once_warm -e MEMBER_COUNT={N} -e VUS={N} -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

실행 흐름은 다음과 같다.

1. `setup()`에서 좌석 1개와 `MEMBER_COUNT`명의 회원을 생성한다.
2. 각 VU가 warm-up 구간 동안 `GET /api/ping`을 호출한다.
3. 모든 VU가 같은 시각까지 대기한다.
4. 모든 VU가 같은 좌석에 대해 조건부 UPDATE hold 요청을 보낸다.

## 구현 방식

조건부 UPDATE 방식은 Redis와 비관적 락을 사용하지 않는다.

DB에 한 번의 update 쿼리를 보내 좌석 상태를 `AVAILABLE`에서 `HOLD`로 변경한다.

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("""
        update Seat s
        set s.status = :holdStatus
        where s.id = :id
        and s.status = :availableStatus
        """)
int holdIfAvailable(
        @Param("id") Long id,
        @Param("availableStatus") SeatStatus availableStatus,
        @Param("holdStatus") SeatStatus holdStatus
);
```

핵심은 `where s.status = :availableStatus` 조건이다.

같은 좌석에 여러 요청이 동시에 들어와도, DB는 row update를 원자적으로 처리한다. 먼저 update에 성공한 요청만 `update count = 1`을 받고, 이후 요청들은 이미 상태가 `HOLD`이므로 `update count = 0`을 받는다.

즉 이 방식은 JPA 비관적 락이 아니라 DB의 원자적 update와 조건절을 이용한 상태 전이 방식이다.

## 테스트 결과

| VUS | hold_success | hold_conflict | hold_unexpected | warm_up_unexpected | hold p95 | 결과 |
|---:|---:|---:|---:|---:|---:|---|
| 3000 | 1 | 2999 | 0 | 0 | 1.46s | `p95<1s` 실패 |
| 4000 | 1 | 3999 | 0 | 0 | 1.86s | `p95<1s` 실패 |
| 5000 | 1 | 4999 | 0 | 0 | 2.37s | `p95<1s` 실패 |
| 6000 | 1 | 5999 | 0 | 0 | 2.89s | `p95<1s` 실패 |
| 8000 | 1 | 7999 | 0 | 0 | 3.95s | `p95<1s` 실패 |
| 9000 | 1 | 8999 | 0 | 0 | 4.38s | `p95<1s` 실패 |

## 결과 해석

모든 구간에서 정합성은 유지되었다.

```text
hold_success = 1
hold_conflict = VUS - 1
hold_unexpected = 0
warm_up_unexpected = 0
```

즉 같은 좌석에 대해 정확히 한 요청만 성공했고, 나머지는 기대한 `409 Conflict`로 실패했다.

하지만 응답 시간은 VUS 증가에 따라 꾸준히 증가했다.

```text
3000 VU: p95 1.46s
4000 VU: p95 1.86s
5000 VU: p95 2.37s
6000 VU: p95 2.89s
8000 VU: p95 3.95s
9000 VU: p95 4.38s
```

3000 VU부터 이미 `p95<1000ms` threshold를 통과하지 못했다.

## 원인

조건부 UPDATE 방식은 비관적 락처럼 애플리케이션에서 명시적으로 `SELECT ... FOR UPDATE`를 호출하지 않는다. 그러나 같은 좌석 row에 대해 모든 요청이 DB update를 시도한다.

요청 흐름은 다음과 같다.

```text
모든 hold 요청이 DB까지 도달
각 요청이 같은 seat row에 UPDATE 시도
첫 요청만 AVAILABLE -> HOLD 변경 성공
나머지는 status 조건 불일치로 update count = 0
각 요청은 DB 응답을 받은 뒤 409 반환
```

정합성은 유지되지만, 경합 요청 전체가 DB까지 들어가기 때문에 Redis 방식보다 DB 부하가 크다.

또한 대량 동시 요청에서는 Tomcat worker thread 대기, DB connection pool 대기, 같은 row update 경합이 함께 발생할 수 있다. 이 때문에 p95가 VUS 증가에 따라 계속 상승했다.

## 비관적 락 방식과 비교

같은 9000 VU 기준:

```text
조건부 UPDATE: p95 4.38s
비관적 락: p95 5.95s
```

이번 결과에서는 조건부 UPDATE 방식이 비관적 락 방식보다 9000 VU 기준 더 빠르게 나왔다.

다만 3000 VU 구간에서는 비관적 락 결과가 더 낮게 관측되었다.

```text
조건부 UPDATE 3000 VU: p95 1.46s
비관적 락 3000 VU: p95 857ms
```

테스트 실행 조건이 완전히 동일하지는 않다. 조건부 UPDATE 테스트는 `START_DELAY_SECONDS=10`, `WARM_UP_SPREAD_SECONDS=10`으로 실행했고, 비관적 락 테스트는 `START_DELAY_SECONDS=30`, `WARM_UP_SPREAD_SECONDS=30`으로 실행했다. 따라서 두 결과를 엄밀히 비교하려면 같은 delay, warm-up window, JVM warm 상태에서 재측정하는 것이 좋다.

## Redis 방식과 비교 포인트

조건부 UPDATE 방식은 모든 경합 요청이 DB까지 도달한다.

반면 Redis 방식은 대부분의 패자 요청이 Redis `SET NX`에서 바로 실패하고 DB까지 가지 않는다.

```text
조건부 UPDATE:
모든 요청 -> WAS -> DB UPDATE 시도

Redis:
모든 요청 -> WAS -> Redis SET NX
1개 요청만 DB UPDATE
나머지는 Redis에서 409 반환
```

따라서 같은 좌석에 수천 명 이상이 동시에 몰리는 선점 경합 상황에서는 Redis 방식이 DB 부하 측면에서 유리하다.

## 결론

조건부 UPDATE 방식은 정합성 측면에서는 정상 동작했다.

하지만 모든 경합 요청이 DB까지 도달하기 때문에 VUS가 증가할수록 hold 응답 시간이 꾸준히 증가했다.

현재 테스트 결과 기준:

```text
정합성: 9000 VU까지 정상
p95 1초 미만: 3000 VU부터 실패
9000 VU: p95 약 4.38초
```

조건부 UPDATE 방식은 Redis 없이도 중복 선점을 막을 수 있는 단순하고 안전한 방식이다. 다만 대량 동시 선점 상황에서는 Redis 방식처럼 DB 앞에서 경합 요청을 먼저 걸러주는 구조가 더 유리하다.
