# 선점 키 소유권 토큰 실제 검증 — 2026-09-09

`reservation.hold_token`과 Lua 비교 삭제(`ReservationHoldKeyManager`)를 현재 소스로 빌드(`bootJar -x test`)해
`local,e2e` 프로필·8186 포트로 기동한 뒤 실제 HTTP API, MariaDB, Redis로 확인했다. 설계와 이유는
`docs/reservation-flow.md` 4절, 운영 DDL은 `docs/sql/2026-09-09-reservation-hold-token.sql`.

## 환경

- 회원 `test1`(memberId 3), 회차 3(2026-09-14 19:00, 활성), 좌석 10241·10242·10243.
- local 프로필은 `ddl-auto: update`라 기동 시 `reservation.hold_token varchar(36) NULL`이 자동 추가됐다.
- Lua 스크립트 자체는 먼저 `redis-cli EVAL`로 확인했다. 다른 토큰 0 반환·키 유지, 같은 토큰 1 반환·키 삭제, 키 없음 0.

## 시나리오와 결과

| # | 시나리오 | 결과 |
|---|---|---|
| 1 | 선점 → 취소 | 예약 29. Redis 값과 DB `hold_token`이 같은 UUID(`c45f09f5-…`), TTL 300초. 취소 200 후 키 없음, 예약 CANCELED, 좌석 AVAILABLE |
| 2 | 취소 직전 남의 키가 들어온 경합 | 예약 30 선점 뒤 Redis 값을 `foreign-owner-token`으로 교체. 취소 200, 예약 CANCELED이지만 **Redis 값은 남의 토큰 그대로** 유지. 이전 코드라면 지워졌을 키다 |
| 3 | SETNX 성공 후 DB 선점 실패 보상 | 좌석 10243을 DB에서 HOLD로 주입(키 없음). 선점 409, 보상 삭제 후 키 없음 |

앱 로그에 `Skipped hold key`(토큰 없는 예약) 0건, ERROR·예외 0건.

## 두 사용자 동시 실행 재현 — 확인됨

자연 발생을 기다리지 않고 `ReservationHoldKeyOwnershipConcurrencyTest`로 만료 처리 커밋과 Redis 삭제 콜백
사이의 타이밍을 고정해 재현했다. 최초 검증에서는 실제 Redis(localhost:6379, DB 15)와 H2를 사용했다.
이후 자동 테스트의 외부 인프라 의존성을 제거해, 현재는 H2와 메모리 Redis 대역으로 실행하며 Redis 유무로 건너뛰지 않는다.

- 만료 처리 스레드가 트랜잭션 안에서 `expireHolds()`를 실행하고, 그 앞에 등록한 동기화 콜백이 커밋 직후 래치에서 멈춘다.
  이 시점에 DB 좌석은 AVAILABLE이고 Redis 키는 없다(사용자 A의 키는 TTL 소멸 가정으로 미리 지움).
- 그 사이 사용자 B가 `holdWithRedis`로 같은 좌석을 선점한다. SETNX 성공, 좌석 HOLD, Redis 값 = B의 토큰.
- 래치를 풀어 만료 측 삭제 콜백을 실행한다. **B의 키가 그대로 남는다.** A는 EXPIRED, 좌석은 B의 HOLD.
- 대조 테스트: 경합 없이 자기 토큰이 남아 있으면 만료 측 삭제가 키를 지운다.
- 변이 확인: `ReservationHoldKeyManager`의 비교 삭제를 옛 무조건 `delete`로 잠시 바꾸면 같은 테스트가
  "expected B token but was null"로 실패한다. 테스트가 경합을 실제로 잡는다는 근거다. 확인 후 원복했다.
- 전체 테스트 348개 통과(실패·오류·skip 0).

## 정리와 한계

- 시나리오 2의 남의 키는 수동 삭제했고 좌석 10243은 AVAILABLE로 복구했다. 예약 29·30은 CANCELED로 보존했다.
- 8186 앱은 종료했다. 기존 컨테이너는 건드리지 않았다.
- 만료 스케줄러는 위 H2 경합 테스트에서 실행했다. MariaDB·HTTP를 통한 만료·환불·보상 취소 전체 흐름은 이 기록의 검증 범위에 포함하지 않았다.
- 시나리오 2는 경합의 결과 상태(남의 키 존재)를 주입해 삭제 판정만 본 것이고, 타이밍 재현은 위 「두 사용자 동시 실행 재현」이 담당한다.

## 자동 경합 테스트의 Redis 의존성 제거

- `StringRedisTemplate`을 테스트 컨텍스트에서 대역으로 교체했다. `ConcurrentHashMap.putIfAbsent`와
  `remove(key, token)`으로 SETNX와 소유권 비교 삭제의 원자적 계약을 제공한다.
- 실제 예약 서비스·만료 스케줄러·H2 트랜잭션은 그대로 실행한다. Redis 접속 확인, DB 15 설정,
  Redis 미기동 시 skip, 외부 Redis 키 정리 코드는 제거했다.
- 대역은 Lua 인터프리터가 아니다. 토큰 전달과 트랜잭션 경합의 회귀를 검증하며, Lua 스크립트 자체의
  실행 근거는 위 실제 Redis 검증 기록으로 구분한다. TTL 만료는 키가 없는 초기 상태로 표현한다.
- 콜백 래치 timeout·인터럽트는 테스트 실패로 처리하고 종료 시 작업 스레드 종료도 확인한다.
- Redis 접속 대상을 `127.0.0.1:1`로 지정하고 연결·명령 timeout을 100ms로 설정한 별도 Gradle init script로
  전체 테스트를 재실행했다. 348개 통과, 실패·오류·skip 0. 실행 명령은
  `./gradlew -I /tmp/event-token-mutation-J4qAze/no-redis.gradle test --rerun-tasks`였다.
- 애플리케이션 소스를 바꾸지 않고 `/tmp`에 무조건 삭제 버전을 별도 컴파일해 테스트 클래스패스 앞에 넣었다.
  경합 테스트는 새 토큰 대신 null이 나와 실패했고, 자기 토큰 삭제 대조 테스트는 통과했다.
  변이 산출물을 제외한 원래 코드로 위 전체 테스트를 통과했다.
