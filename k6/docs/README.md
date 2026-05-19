# k6 부하 테스트

## 사전 준비

먼저 API 서버를 실행한다.

```powershell
.\gradlew.bat bootRun
```

기본 API 주소는 `http://localhost:8080/api`다.

## 좌석 생성 부하 테스트

`/schedule-seats` API가 생성된 좌석 ID를 반환하므로, 이 스크립트는 별도 준비 데이터 없이 실행할 수 있다.

```powershell
k6 run .\k6\seat-create-load.js
```

부하를 조절하려면 `VUS`, `DURATION` 값을 변경한다.

```powershell
k6 run -e VUS=50 -e DURATION=1m .\k6\seat-create-load.js
```

## 예약 선점 경합 테스트

여러 사용자가 같은 좌석을 동시에 선점하려는 상황을 테스트한다. 정상적인 경우 정확히 한 요청만 성공하고, 나머지는 `Schedule seat is not available` 응답으로 실패해야 한다.

스크립트는 `setup()`에서 좌석 1개와 `MEMBER_COUNT`명의 회원을 생성한 뒤, 같은 좌석에 대해 동시 hold 요청을 보낸다.

### 지속 경합 테스트

기본 모드다. `VUS`명의 사용자가 `DURATION` 동안 같은 좌석에 반복적으로 hold 요청을 보낸다.

```powershell
k6 run .\k6\reservation-hold-contention.js
```

부하를 조절하려면 다음처럼 실행한다.

```powershell
k6 run -e MEMBER_COUNT=100 -e VUS=100 -e DURATION=30s .\k6\reservation-hold-contention.js
```

### 원샷 경합 테스트

`VUS`명의 사용자가 각자 한 번씩 같은 좌석에 hold 요청을 보낸다. 모든 VU는 같은 미래 시각까지 대기한 뒤 요청을 보내므로, k6가 로컬에서 스케줄링할 수 있는 범위 안에서 최대한 동시에 요청이 시작된다.

```powershell
k6 run -e SCENARIO=once -e MEMBER_COUNT=100 -e VUS=100 .\k6\reservation-hold-contention.js
```

VU 시작 시간이 부족하면 동시 요청 기준 시각을 뒤로 미룬다.

```powershell
k6 run -e SCENARIO=once -e MEMBER_COUNT=100 -e VUS=100 -e START_DELAY_SECONDS=10 .\k6\reservation-hold-contention.js
```

### warm-up 포함 원샷 경합 테스트

`VUS`명의 사용자가 warm-up 구간 동안 `GET /api/ping`을 나누어 호출한 뒤, 같은 시각까지 대기하고 한 번씩 hold 요청을 보낸다.

이는 사용자가 페이지를 미리 열어둔 뒤 예약 오픈 시각에 동시에 예약 버튼을 누르는 상황에 더 가깝다.

```powershell
k6 run -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

Redis hold 경로로 같은 시나리오를 실행하려면 다음처럼 실행한다.

```powershell
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

비관적 락 hold 경로로 같은 시나리오를 실행하려면 다음처럼 실행한다.

```powershell
k6 run -e HOLD_IMPL=pessimistic -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

### 시나리오 옵션

- `SCENARIO=sustained`: 기본값. 100명의 사용자가 30초 동안 반복 요청한다.
- `SCENARIO=once`: 100명의 사용자가 각자 한 번씩 요청한다.
- `SCENARIO=once_warm`: 100명의 사용자가 warm-up ping 후 같은 시각에 한 번씩 요청한다.
- `MEMBER_COUNT`: `setup()`에서 생성할 회원 수.
- `VUS`: 동시에 실행할 가상 사용자 수.
- `DURATION`: 지속 테스트 시간 또는 원샷 테스트의 최대 실행 시간.
- `START_DELAY_SECONDS`: `setup()` 이후 동시 hold 요청까지 대기할 시간. 기본값은 5초.
- `WARM_UP_SPREAD_SECONDS`: hold 요청 전 warm-up ping을 분산할 시간. 기본값은 `START_DELAY_SECONDS`.
- `SETUP_TIMEOUT`: `setup()` 최대 실행 시간. 기본값은 `60s`.
- `HOLD_IMPL=db`: `/reservations/conditional/hold` 경로를 사용한다.
- `HOLD_IMPL=redis`: `/reservations/hold` 경로를 사용한다.
- `HOLD_IMPL=pessimistic`: `/reservations/pessimistic/hold` 경로를 사용한다.

API 서버 주소가 다르면 `BASE_URL`을 지정한다.

```powershell
k6 run -e BASE_URL=http://localhost:8080/api .\k6\seat-create-load.js
```

## 결과 해석

먼저 다음 지표를 확인한다.

- `http_req_duration{name:hold_same_seat}`: 예약 hold API 응답 시간 분포. `p(95)`, `p(99)`를 확인한다.
- `http_req_failed`: HTTP 상태 코드 기준 실패율. 이 테스트에서는 기대한 `409 Conflict`도 포함될 수 있다.
- `hold_success`: 예약 선점 성공 수.
- `hold_conflict`: 이미 선점된 좌석에 대한 기대 충돌 수.
- `hold_unexpected`: 기대한 성공 또는 충돌이 아닌 비정상 hold 실패율.
- `warm_up_unexpected`: `SCENARIO=once_warm`에서 warm-up ping 실패율.
