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

`setup()`에서 공연장·이벤트·회차와 좌석 `SEAT_COUNT`개를 새로 만들고, 회원 `MEMBER_COUNT`명을 로그인시킨 뒤 hold
요청을 보낸다. 회원은 실행마다 만들지 않는다. 로그인 ID `MEMBER_PREFIX-1` ~ `MEMBER_PREFIX-N`을 재사용하며, DB에
없는 번호만 그 실행에서 가입시킨다. 좌석은 선점되면 상태가 바뀌므로 실행마다 새로 만든다.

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
- `MEMBER_COUNT`: 사용할 회원 수. VU가 회원보다 많으면 회원을 돌려 쓴다
- `MEMBER_PREFIX`: 재사용할 회원의 로그인 ID 접두사. 기본 `k6-member`(비밀번호 `1234`). 로컬 DB 전용
- `VUS`: 동시 가상 사용자 수
- `DURATION`: 지속 테스트 시간 또는 원샷 최대 실행 시간
- `START_DELAY_SECONDS`: `setup()` 이후 동시 발사까지 대기 시간. 기본 5초
- `WARM_UP_SPREAD_SECONDS`: warm-up ping 분산 시간. 기본 `START_DELAY_SECONDS`
- `SETUP_TIMEOUT`: `setup()` 최대 시간. 기본 `60s` (MEMBER_COUNT가 크면 늘린다)
- `SETUP_CONCURRENCY`: `setup()`에서 회원 로그인(없으면 가입)을 동시에 보내는 수. 기본 `20`. 서버가 요청마다 비밀번호 해시를 계산해 한 명씩 보내면 회원 200명 가입·로그인에 약 27초가 걸린다. `1`이면 한 명씩 보낸다
- `BASE_URL`: API 주소. 기본 `http://localhost:8080/api`
- `BASE_URLS`: 서버를 여러 대 띄웠을 때 API 주소를 쉼표로 나열한다(예: `http://localhost:8080/api,http://localhost:8081/api`). VU가 번호 순서대로 한 대씩 나눠 맡고, 준비 단계는 첫 번째 주소로만 보낸다. 지정하면 `BASE_URL`보다 우선한다
- `ADMIN_LOGIN_ID` / `ADMIN_PASSWORD`: setup용 관리자 계정 (필수)

VU가 1만 명을 넘는 실행을 연달아 돌릴 때는 실행 사이에 30초 넘게 둔다. 닫힌 연결이 임시 포트를 30초 동안 붙잡아(macOS 기본 임시 포트 16,384개), 바로 이어 돌리면 warm-up이 `can't assign requested address`로 실패하고 결과가 오염된다. `warm_up_unexpected`가 0이 아닌 실행은 버린다.

## 결과 지표

- `http_req_duration{name:hold_same_seat}`: hold API 응답 시간 분포 (`p(95)`, `p(99)`)
- `hold_success` / `hold_conflict`: 선점 성공 수 / 기대한 409 충돌 수
- `hold_unexpected`: 성공도 기대 충돌도 아닌 응답 비율. 0이어야 정상
- `warm_up_unexpected`: `once_warm`에서 warm-up ping 실패율

런마다 전용 데이터(`K6-VENUE-*`, `K6-EVENT-*`, `k6-*` 회원)가 생기므로 측정 후 정리한다.
