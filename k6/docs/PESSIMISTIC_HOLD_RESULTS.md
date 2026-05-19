# 비관적 락 예약 선점 부하 테스트 결과

## 테스트 범위

이 문서는 `HOLD_IMPL=pessimistic` 경로의 예약 선점 부하 테스트 결과를 정리한다.

테스트 대상 API:

```text
POST /api/reservations/pessimistic/hold
```

테스트 명령 형식:

```powershell
k6 run -e HOLD_IMPL=pessimistic -e SCENARIO=once_warm -e MEMBER_COUNT={N} -e VUS={N} -e START_DELAY_SECONDS=30 -e WARM_UP_SPREAD_SECONDS=30 -e SETUP_TIMEOUT=5m -e DURATION=60s .\k6\reservation-hold-contention.js
```

실행 흐름은 다음과 같다.

1. `setup()`에서 좌석 1개와 `MEMBER_COUNT`명의 회원을 생성한다.
2. 각 VU가 warm-up 구간 동안 `GET /api/ping`을 호출한다.
3. 모든 VU가 같은 시각까지 대기한다.
4. 모든 VU가 같은 좌석에 대해 비관적 락 hold 요청을 보낸다.

## 구현 방식

비관적 락 hold 경로는 Redis를 사용하지 않는다.

좌석 row를 비관적 쓰기 락으로 조회한 뒤 상태를 확인하고, `AVAILABLE`이면 `HOLD`로 변경한다.

```java
ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(request.scheduleSeatId())
        .orElseThrow(() -> new IllegalArgumentException("Seat not found."));

if (scheduleSeat.getStatus() != ScheduleSeatStatus.AVAILABLE) {
    throw new IllegalStateException("Schedule seat is not available.");
}

seat.hold();
```

`findByIdForUpdate()`는 `PESSIMISTIC_WRITE`를 사용한다.

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select s from Seat s where s.id = :id")
Optional<Seat> findByIdForUpdate(@Param("id") Long id);
```

이 방식은 같은 좌석에 요청이 몰리면 실패할 요청들도 row lock 대기열에 들어갈 수 있다. 따라서 정합성은 유지되지만, 대량 경합에서는 응답 시간이 빠르게 증가할 수 있다.

## 테스트 결과

| VUS | hold_success | hold_conflict | hold_unexpected | warm_up_unexpected | hold p95 | 결과 |
|---:|---:|---:|---:|---:|---:|---|
| 3000 | 1 | 2999 | 0 | 0 | 857ms | `p95<1s` 통과 |
| 4000 | 1 | 3999 | 0 | 0 | 1.18s | `p95<1s` 실패 |
| 5000 | 1 | 4999 | 0 | 0 | 1.49s | `p95<1s` 실패 |
| 6000 | 1 | 5999 | 0 | 0 | 1.77s | `p95<1s` 실패 |
| 7000 | 1 | 6999 | 0 | 0 | 2.19s | `p95<1s` 실패 |
| 9000 | 1 | 8999 | 0 | 0 | 5.95s | 크게 악화 |

## 결과 해석

모든 구간에서 정합성은 유지되었다.

```text
hold_success = 1
hold_conflict = VUS - 1
hold_unexpected = 0
warm_up_unexpected = 0
```

즉 같은 좌석에 대해 정확히 한 요청만 성공했고, 나머지는 기대한 `409 Conflict`로 실패했다.

하지만 응답 시간은 VUS 증가에 따라 빠르게 악화되었다.

```text
3000 VU: p95 857ms
4000 VU: p95 1.18s
5000 VU: p95 1.49s
6000 VU: p95 1.77s
7000 VU: p95 2.19s
9000 VU: p95 5.95s
```

특히 9000 VU에서는 `avg=4.6s`, `med=4.59s`, `p95=5.95s`로, 일부 요청만 튄 것이 아니라 대부분의 hold 요청이 수 초 단위로 밀렸다.

## 원인

비관적 락 방식에서는 같은 좌석 row에 요청이 몰리면 다음과 같은 흐름이 발생한다.

```text
1번 요청이 row lock 획득
나머지 요청은 같은 row lock 대기
1번 요청 commit
다음 요청 lock 획득
이미 HOLD 상태 확인
409 반환
다음 요청 lock 획득
이미 HOLD 상태 확인
409 반환
...
```

즉 실패할 요청들도 DB row lock을 기다린 뒤에야 실패 응답을 받을 수 있다. 이 때문에 동시 요청 수가 늘어날수록 p95가 빠르게 증가한다.

## 결론

비관적 락 방식은 정합성 측면에서는 정상 동작했다.

하지만 같은 좌석에 수천 명이 동시에 접근하는 선점 경합 상황에서는 lock 대기 때문에 성능이 빠르게 나빠졌다.

현재 테스트 결과 기준:

```text
정합성: 9000 VU까지 정상
p95 1초 미만: 3000 VU까지 통과
4000 VU 이상: p95 1초 초과
9000 VU: p95 약 5.95초
```

따라서 대량 동시 선점 상황에서는 비관적 락 단독 방식보다 Redis `SET NX` 또는 조건부 `UPDATE` 방식과 비교하는 것이 필요하다. Redis 방식은 경합 요청 대부분을 DB 앞에서 차단하므로, 비관적 락 방식보다 대량 동시 요청에 유리할 가능성이 높다.
