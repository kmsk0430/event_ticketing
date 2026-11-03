# k6 부하 테스트

측정 결과와 해석은 [`docs/seat-hold-benchmark.md`](../../docs/seat-hold-benchmark.md)에서 관리한다.
이 문서는 스크립트 실행 방법만 다룬다.

## 사전 준비

API 서버를 실행한다. 기본 API 주소는 `http://localhost:8080/api`다.

```bash
./gradlew bootRun
```

두 스크립트 모두 `setup()`에서 공연장·이벤트·회차·좌석을 관리자 API(`/admin/**`)로 생성하므로
**관리자 계정이 필요하다.** 최초 SUPER_ADMIN 등록 절차는 `docs/admin-authorization.md` 참조.
계정은 `ADMIN_LOGIN_ID`/`ADMIN_PASSWORD` 환경변수로 넘긴다.

비교용 선점 API(`conditional`/`pessimistic`)는 `local`/`test` profile에서만 노출된다.

## 좌석 생성 부하 테스트

```bash
k6 run -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/seat-create-load.js
k6 run -e VUS=50 -e DURATION=1m -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/seat-create-load.js
```

## 예약 선점 경합 테스트

여러 사용자가 같은 좌석을 동시에 선점하려는 상황을 테스트한다. 정상이라면 좌석당 정확히 한
요청만 성공하고 나머지는 HTTP 409와 `code: SCHEDULE_SEAT_NOT_AVAILABLE`로 실패해야 한다.
`hold_conflict`는 이 상태·코드 조합으로 집계한다. 문구는 판정에 사용하지 않으며,
다른 409(예: `CONCURRENT_UPDATE`)와 JSON이 아닌 응답은 `hold_unexpected`로 집계한다.

`setup()`에서 좌석 `SEAT_COUNT`개와 회원 `MEMBER_COUNT`명을 생성한 뒤 hold 요청을 보낸다.

### 지속 경합 (기본)

`VUS`명이 `DURATION` 동안 같은 좌석에 반복 요청한다.

```bash
k6 run -e MEMBER_COUNT=100 -e VUS=100 -e DURATION=30s \
  -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/reservation-hold-contention.js
```

### 원샷 경합

`VUS`명이 같은 미래 시각까지 대기한 뒤 각자 한 번씩 요청한다.

```bash
k6 run -e SCENARIO=once -e MEMBER_COUNT=100 -e VUS=100 \
  -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/reservation-hold-contention.js
```

### warm-up 포함 원샷 경합

warm-up 구간에 `GET /api/ping`으로 커넥션을 미리 연 뒤 같은 시각에 일제히 요청한다.
사용자가 페이지를 열어두고 오픈 시각에 예약 버튼을 누르는 상황에 가장 가깝다. 비교 측정의
기본 시나리오다.

```bash
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=100 -e VUS=100 \
  -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/reservation-hold-contention.js
```

### 좌석 분산(무경합) 시나리오

`SEAT_COUNT`를 VUS와 같게 주면 전원이 서로 다른 좌석을 선점한다. 경합 없는 성공 경로의
처리량·지연 비교용이다.

```bash
k6 run -e SCENARIO=once_warm -e VUS=100 -e MEMBER_COUNT=100 -e SEAT_COUNT=100 \
  -e HOLD_IMPL=redis -e ADMIN_LOGIN_ID=<id> -e ADMIN_PASSWORD=<pw> k6/reservation-hold-contention.js
```

### 옵션

- `HOLD_IMPL`: `redis`(기본 서비스 경로) | `db`(조건부 업데이트) | `pessimistic`(비관적 락). 기본 `db`
- `SCENARIO`: `sustained`(기본) | `once` | `once_warm`
- `SEAT_COUNT`: 생성·선점할 좌석 수. 1이면 전원 동일 좌석 경합, N이면 좌석 N개 분산. 기본 1
- `MEMBER_COUNT`: `setup()`에서 생성할 회원 수
- `VUS`: 동시 가상 사용자 수
- `DURATION`: 지속 테스트 시간 또는 원샷 최대 실행 시간
- `START_DELAY_SECONDS`: `setup()` 이후 동시 발사까지 대기 시간. 기본 5초
- `WARM_UP_SPREAD_SECONDS`: warm-up ping 분산 시간. 기본 `START_DELAY_SECONDS`
- `SETUP_TIMEOUT`: `setup()` 최대 시간. 기본 `60s` (MEMBER_COUNT가 크면 늘린다)
- `BASE_URL`: API 주소. 기본 `http://localhost:8080/api`
- `ADMIN_LOGIN_ID` / `ADMIN_PASSWORD`: setup용 관리자 계정 (필수)

## 결과 지표

- `http_req_duration{name:hold_same_seat}`: hold API 응답 시간 분포 (`p(95)`, `p(99)`)
- `hold_success` / `hold_conflict`: 선점 성공 수 / 기대한 409 충돌 수
- `hold_unexpected`: 성공도 기대 충돌도 아닌 응답 비율. 0이어야 정상
- `warm_up_unexpected`: `once_warm`에서 warm-up ping 실패율

런마다 전용 데이터(`K6-VENUE-*`, `K6-EVENT-*`, `k6-*` 회원)가 생기므로 측정 후 정리한다.
