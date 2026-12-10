# Verification Guide

이 문서는 구현 완료 여부가 아니라 검증 방법과 실행 주체를 관리한다.
기능 구현 순서는 `docs/todo.md`, 결제 정책과 상태 전이는 `docs/payment.md`에서 관리한다.
기능 단위로 검증 방식·상태·남은 실패 케이스를 모아 본 요약은 `docs/feature-checklist.md`에 있다.

## 표시 기준

- `[자동]`: 테스트 코드, 정적 분석, 빌드로 반복 검증한다. Codex가 실행할 수 있다.
- `[로컬]`: Docker, 실제 Redis/MariaDB, 실행 중인 애플리케이션이나 브라우저 자동화로 검증한다.
  Codex가 로컬 환경에서 실행할 수 있다.
- `[외부]`: Toss 같은 외부 서비스의 테스트 환경과 네트워크가 필요하다. 환경이 준비되면 Codex가
  가능한 범위까지 실행한다.
- `[사용자]`: 실제 기기 경험, 본인 인증, 운영 판단처럼 사용자가 직접 확인해야 한다.
- `[티어 H · 직접 검토]`: 자동·로컬 검증이 성공해도 인증, 권한, 결제, 환불, 데이터 정합성 또는
  동시성 영향이 크므로 사용자가 diff와 결과를 직접 확인한다.

검증을 완료할 때는 항목을 삭제하지 않고 끝에 `완료 YYYY-MM-DD`와 실행 결과 또는 근거를 남긴다.

## 2026-09-07 수정 후 재검증

발견 결함 3건은 수정 후 재검증했다. 비활성 상품 차단과 202 화면은 회귀 테스트로 확인했고,
실제 두 앱8183/8184에서 실패 복구 단일 처리·retry 3→4·백오프 중 재처리0,
성공 복구 단일 처리·CANCELED/REFUNDED·승인/환불 원장 각1건을 확인했다.
상세 주입 조건과 제약은 직접 검증 기록의 「3건 수정 후 재검증」 참조.
아래 미해결 문구는 수정 전 실행 이력이며, 전체 미검증 범위는 그대로 남는다.

## 2026-09-07 직접 검증 및 재개 결과

실행 근거·ID·확인 등급·제약은 [직접 검증 기록](direct-verification-20260907.md)에 보존한다.
전체 기능 검증 완료가 아니며 기존 자동 테스트 실행 결과로 대신하지 않았다.

- **확인됨 / 로컬 완료**: Redis 키 소실 시 DB 중복 선점 차단·실패 키 누수0, 고아 키 자연 만료 후 선점 성공(예약24·25).
- **확인됨 / 로컬 완료**: 일반 사용자 관리자 화면 차단, 비활성 회차 조회·선점 차단, 활성 공연장 좌석만 회차에 복사,
  이력 없는 상품 수정·비활성화와 예약 이력 있는 상품 변경 차단(공연장7·이벤트9·회차12).
- **확인됨 / 로컬 부분 완료**: 실제 좌석 행 잠금에서 선점 API가3,038ms에500으로 종료. DB AVAILABLE·키0 유지 후
  잠금 해제와 재선점 성공. JPA 비관적 조회·일반 query5초·Hikari 고갈5초는 아직 미실행.
- **확인됨 / 로컬 부분 완료**: PG 대역 동시 환불2건200/202, 재요청200. 예약26 REFUNDED·결제15 CANCELED,
  승인/환불 원장 각1건. 실제 PG 호출 횟수·외부 멱등성은 미확인.
- **확인됨 / 로컬 부분 완료**: Prometheus8080 target UP 및 HTTP·JVM·Tomcat·Hikari 시계열 조회.
  Grafana 인증 이후 datasource·그래프 화면은 미완료.
- **확인됨 / 결함 미해결 · 직접 확인 권장**: 비활성 이벤트의 회차를 통한 선점·ready 우회, CONFIRMING202 화면의
  결제 성공 단정, 두 앱의 복구 중복 처리와 retry count 유실. 재현 근거는 직접 검증 기록의 발견 문제1~3 참조.

아래 기존 항목의 과거 완료 표기는 해당 실행 범위에 한정한다. 위 결함이나 미실행 경계를 통과한 것으로 해석하지 않는다.

## 자동 검증

### 인증·회원

- `[자동][티어 H · 직접 검토]` 회원 가입·로그인·토큰 재발급·로그아웃 성공/실패 API 테스트
- `[자동][티어 H · 직접 검토]` 로그인마다 서로 다른 `sessionId`가 발급되는지 확인
  — 자동 완료 2026-08-21, `AuthServiceTest`
- `[자동][티어 H · 직접 검토]` 현재 기기 로그아웃이 해당 refresh 세션과 access token만 폐기하는지 확인
  — 자동 완료 2026-08-21, `AuthServiceTest`·`TokenRedisRepositoryTest`. 2026-12-07 refresh 세션을 DB로 옮긴 뒤
  `AuthServiceTest`·`RefreshSessionRotationTest`로 재확인. 2026-12-10 access token도 DB 세션 행으로 판정하도록
  바꾼 뒤 `AccessTokenSessionCheckTest`로 재확인(`TokenRedisRepositoryTest`는 삭제)
- `[자동][티어 H · 직접 검토]` 회원 탈퇴가 모든 refresh 세션을 삭제하고 회원 단위 access token 차단을
  등록하는지 확인 — 자동 완료 2026-08-21, `MemberServiceTest`·`TokenRedisRepositoryTest`. 2026-12-07 DB 세션 행
  삭제 기준으로 `MemberServiceTest`·`RefreshSessionRotationTest` 재확인. 2026-12-10부터 회원 단위 Redis 차단을
  등록하지 않고 세션 행 삭제와 회원 상태로 막는다(`AccessTokenSessionCheckTest`)
- `[자동][티어 H · 직접 검토]` refresh token을 DB에 저장하지 않고 세션 행의 세대만 두는지, 재발급 때 같은 행의 세대가
  넘어가는지 확인 — 자동 완료 2026-12-07, `RefreshSessionRotationTest`
- `[자동][티어 H · 직접 검토]` 이미 교체된 세대의 refresh token 재사용 시 세션 삭제가 커밋되고 최신 토큰까지 거절되는지,
  세대가 넘어간 뒤 10초 안에는 직전·현재 세대 토큰이 섞여 와도(여러 탭) 모두 허용되고 세대가 다시 넘어가지 않는지 확인
  — 자동 완료 2026-12-07, `RefreshSessionRotationTest`
- `[자동][티어 H · 직접 검토]` 탈퇴 회원 access token이 인증되지 않는지 확인
  — 자동 완료 2026-08-21, `JwtAuthenticationFilterTest`. 2026-12-10 `AccessTokenSessionCheckTest`로 재확인
- `[자동][티어 H · 직접 검토]` access token을 DB의 세션 행과 회원 상태로 판정하는지 검증: 로그아웃한 기기만 즉시
  401, 탈퇴 시 모든 기기 401, 리프레시 재사용으로 폐기된 세션의 access token 401, 세션 행 없는 토큰 401, 관리자는
  역할·`tokenVersion`까지 대조, 인증 경로가 Redis를 호출하지 않음 — 자동 완료 2026-12-10,
  `AccessTokenSessionCheckTest`·`JwtAuthenticationFilterTest`·`SecurityConfigTest`. (2026-08-21의 "일반 사용자는
  회원 DB를 조회하지 않는다"는 항목은 이 변경으로 폐기)
- `[자동][티어 H · 직접 검토]` 탈퇴 트랜잭션이 커밋되기 전에 들어온 재발급이 세션 행 락에서 기다렸다가 거절되는지 확인
  — 자동 완료 2026-12-10, `RefreshSessionRotationTest`(행 락을 빼면 실패하는 것 확인)
- `[자동][티어 H · 직접 검토]` 관리자 권한 변경 전 access token이 즉시 거부되는지 확인
- `[자동]` 로그인 상태 유지 미선택 쿠키에는 `Max-Age`가 없고 선택 쿠키에는 30일 `Max-Age`가 있는지 확인
  — 자동 완료 2026-08-21, `AuthControllerTest`
- `[자동][티어 H · 직접 검토]` `member.login_id` DB unique 제약과 중복 가입 409 응답 확인
  — 자동 완료 2026-08-21, `MemberServiceTest`

### 예약·결제·복구

- `[자동][티어 H · 직접 검토]` 결제/예약 상태 전이와 허용되지 않은 상태 전이 거부
- `[자동][티어 H · 직접 검토]` `CANCELING` 복구가 `PaymentCancellationType`에 따라 분기되는지 확인
- `[자동][티어 H · 직접 검토]` 승인·환불·취소 재요청 멱등성 확인
- `[자동][티어 H · 직접 검토]` PG timeout과 결과 불명확 시 상태를 성급하게 실패로 종결하지 않는지 확인
- `[자동][티어 H · 직접 검토]` 복구 백오프·상한·`manualReviewRequired` 대상 이탈 확인
- `[자동][티어 H · 직접 검토]` 복구 성공 시 미해결 `payment_failure`가 종결되는지 확인
- `[자동][티어 H · 직접 검토]` 복구 lease/token 소유권과 동시 claim 단일 작업자 성공 확인
- `[자동]` 복구 대상 응답의 `recoveryRetryCount`·`manualReviewRequired`·`nextRecoveryAt` 확인
- `[자동][티어 H · 직접 검토]` 수동 개입 3종의 허용 상태 검증, PG 불명확 시 무변경, 취소 멱등키
  재사용, 완료·실패별 상태 전이 확인 — 자동 완료 2026-08-21, `PaymentManualActionServiceTest`
- `[로컬][티어 H · 직접 검토]` 수동 개입 3종 API의 권한·검증·상태 전이 로컬 E2E
  — 로컬 완료 2026-08-21, sync-confirming은 실제 Toss 조회 `DONE`으로 `CONFIRMING`→`APPROVED`
  종결과 결제수단 재수화 확인, retry-finalize는 예약 `RESERVED`·좌석 확정·재시도 카운터 리셋 확인,
  manual-refund는 실제 Toss 취소 404에서 `CANCEL_FAILED`+고정 멱등키+실패 이력(PG 응답 원문) 확인.
  RESERVED 예약 409, 빈 사유 400, 일반 사용자 403, 감사 로그 `action/before/after/outcome/reason` 확인
- `[외부][티어 H · 직접 검토]` 실제 Toss 테스트 결제로 수동 환불 실행과 PG 취소 **성공** 결과 대조
  (새 테스트 결제 생성 후 실행 — 기존 검증용 결제는 환불로 소모하지 않는다)
- `[자동]` REST Docs 생성과 API 요청·응답 예시 확인

### 품질·문서

- `[자동]` 백엔드 전체 테스트와 `git diff --check`
  — 자동 완료 2026-08-21, Gradle 전체 테스트 성공·diff 오류 없음
- `[자동]` 프론트엔드 타입 검사·린트·단위 테스트·프로덕션 빌드
  — 자동 완료 2026-08-21, typecheck·lint·38개 테스트·Next.js build 성공
- `[자동]` `README.md`, `docs/payment.md`, REST Docs와 실제 API 계약의 정적 대조
- `[자동][티어 H · 직접 검토]` 테스트가 보장하지 못하는 트랜잭션·Redis·DB·외부 호출 크래시 구간 분석

## 로컬 통합 검증

### 인증·회원

- `[로컬][티어 H · 직접 검토]` 실제 Redis와 두 개의 독립 쿠키 세션으로 같은 계정에 동시 로그인
  — 로컬 완료 2026-08-21, 서로 다른 세션 2개 저장 확인
- `[로컬][티어 H · 직접 검토]` 두 세션이 각각 refresh token을 독립적으로 재발급하는지 확인
  — 로컬 완료 2026-08-21, 두 요청 모두 200·세션 수 2 유지
- `[로컬][티어 H · 직접 검토]` 한 세션 로그아웃 후 다른 세션의 access·refresh 인증이 유지되는지 확인
  — 로컬 완료 2026-08-21, 로그아웃 세션 401·다른 세션 200·Redis 세션 수 1
- `[로컬][티어 H · 직접 검토]` 회원 탈퇴 직후 모든 세션의 기존 access·refresh token이 거부되는지 확인
  — 로컬 완료 2026-08-21, Redis 세션 0·회원 차단 키 생성·다른 기기 access/refresh 모두 401
- `[로컬][티어 H · 직접 검토]` refresh 세션 DB 저장 전환 후 재검증: 운영 DDL 실행과 `validate` 기동, 새로고침·다중 탭
  재발급, 로그아웃·탈퇴 시 `refresh_session` 행 삭제, Redis를 비운 뒤에도 재발급이 되는지 확인
  — 로컬 완료 2026-12-07(Playwright Chromium, 30항목 통과). 1차 실행(토큰 해시 저장 구현)은 28항목 중 26 통과였고
  탭 4개 동시 로드 6회 중 4회에서 재발급 401과 세션 삭제가 발생했다. 세대 방식으로 교체한 뒤 재실행해 탭 동시 로드
  10회(4개 9회·8개 1회) 모두 200·재로그인 0회, DDL·validate·Redis FLUSHDB 후 유지·재사용 감지·로그아웃·탈퇴 통과.
  위 2026-08-21 항목은 Redis 저장 시절의 결과다
- `[로컬][티어 H · 직접 검토]` Redis가 내려가거나 응답하지 않아도 인증·재발급·로그아웃·탈퇴가 동작하는지 확인
  — 로컬 완료 2026-12-10(API 28항목 + Playwright Chromium 8항목 통과). 전환 전에는 Redis 중지 시 인증 API 401·
  재발급 500·브라우저 로그인 화면 이동, 일시정지 시 60초 대기를 재현했다. 전환 후 Redis 중지 상태에서 보호 API·
  재발급·로그인 200, 로그아웃한 기기와 탈퇴 회원의 access token 즉시 401, 일시정지 상태에서 보호 API 13ms,
  인증 1건당 DB SELECT 1회. 선점은 Redis 중지 시 500으로 실패한다(범위 밖, `todo.md` 결정 포인트)
- `[로컬]` 브라우저 컨텍스트 재생성 후 로그인 상태 유지 선택/미선택 쿠키 동작 확인
- `[로컬][티어 H · 직접 검토]` 실제 MariaDB에서 동일 `loginId` 동시 가입 시 한 건만 성공하고 나머지가
  409인지 확인 — 로컬 완료 2026-08-21, 동시 응답 200/409·DB 최종 행 1개
- `[로컬][티어 H · 직접 검토]` MariaDB `member.login_id` unique 인덱스 적용 여부와 기존 중복 데이터 확인
  (`scripts/migrate-local-member-login-id-unique.sql` 적용 후 확인)
  — 로컬 완료 2026-08-21, 기존 중복 0건·`uk_member_login_id` BTREE UNIQUE 확인

### 예약·좌석

- `[로컬]` 이벤트·회차·좌석 생성과 조회
- `[로컬][티어 H · 직접 검토]` Redis 기반 좌석 선점과 DB 상태의 정합성 확인
  — 로컬 완료 2026-09-04, 불일치 두 방향을 인위로 만들어 복구 경로 확인(회차 1, 회원 test1=A·test2=B).
  (1) DB `HOLD`·Redis 키 없음: A가 좌석 1 선점(예약 7) 후 키를 `DEL`, B가 같은 좌석 선점 → 409,
  B의 `SETNX` 키 `EXISTS=0`(catch 블록 삭제), DB는 A의 `HOLD` 1건 유지 — 조건부 업데이트가 중복 선점을 막고
  키 누수 없음. (2) Redis 고아 키·DB 예약 없음: 좌석 2에 `SET ... 999 EX 40`으로 키만 심고 A 선점 → 409,
  고아 키는 값·TTL 그대로 유지되어 만료까지 좌석 차단, TTL 만료 후 재시도 → 200(예약 8).
  만료 스케줄러는 DB `HOLD`만 순회하므로 고아 키를 대상으로 삼지 않으며, 이 방향의 복구 경로는 TTL(5분)만이다
- `[로컬][티어 H · 직접 검토]` 예약 HOLD 만료와 Redis 선점 키 해제 확인
  — 로컬 완료 2026-09-04, 예약 7의 `hold_expired_at`을 1분 과거로 UPDATE(17:55:27) → 스케줄러가 17:55:51에
  처리, `reservation` `EXPIRED`·`schedule_seat` `AVAILABLE`·Redis `EXISTS=0`. 실행 지연 24초(주기 30초 이내)
- `[로컬][티어 H · 직접 검토]` 결제 전 예약 취소와 좌석 해제 확인
- `[자동][티어 H · 직접 검토]` 예약 확정 커밋 전 Redis 선점 키 유지, 커밋 후 삭제, 롤백 시 유지 확인
  — 자동 완료 2026-08-21, `ReservationHoldKeyManagerTest`·`ReservationServiceRedisTest`
- `[로컬][티어 H · 직접 검토]` 실제 화면에서 좌석 선점·Toss 테스트 결제 후 예약·좌석 DB 확정과
  Redis 선점 키 삭제 확인
  — 로컬 완료 2026-08-21, 예약 `6`·결제 `5`, `RESERVED`/`APPROVED`, Redis `EXISTS=0`

### 결제·복구

- `[로컬][티어 H · 직접 검토]` mock PG 기반 결제 승인 중 `PAYMENT_PENDING` 전환과 최종 확정
- `[로컬][티어 H · 직접 검토]` `CONFIRMING`·`APPROVED`·`CANCELING` 자동/수동 복구
- `[로컬][티어 H · 직접 검토]` 반복 실패 시 `recoveryRetryCount`와 `nextRecoveryAt`의 실제 시간 변화
- `[로컬][티어 H · 직접 검토]` 백오프 이전 대상 제외와 상한 도달 후 자동 복구 대상 이탈
- `[로컬][티어 H · 직접 검토]` 자동 스케줄러와 관리자 수동 복구 동시 실행 시 중복 종결·상태 역전 방지
- `[로컬][티어 H · 직접 검토]` 다중 애플리케이션 인스턴스에서 동일 복구 대상의 단일 lease 소유자 처리
- `[로컬][티어 H · 직접 검토]` 일반 환불·자동 복구·수동 복구가 겹쳐도 같은 취소 멱등키를 사용하는지 확인
- `[로컬][티어 H · 직접 검토]` 수동 검토 결제 목록·단건 PG/로컬 상태 대조 API의 권한, 대상 검증,
  조회 전용 동작 확인 — 로컬 완료 2026-08-21, 실제 Toss 테스트 결제(`5`) 조회 `FOUND`와
  `paymentKey`/`orderId`/금액 3필드 일치, 가짜 키 `NOT_FOUND` 매핑, 비대상 결제 400, 일반 사용자 403,
  대조 후 결제·예약·실패 이력 불변(`updated_at` 동일) 확인
- `[로컬][티어 H · 직접 검토]` 일반 결제 원장 행의 단건 Toss 대사 API·화면과 조회 전용 동작 확인
  — 로컬 완료 2026-08-26, 결제 `1`은 로컬 `APPROVED`/90,000원/CARD·예약 `RESERVED`이나 현재
  Toss 조회는 `NOT_FOUND`. API `200`과 화면 `PG 결제 없음` 표시, 대사 전후 결제·예약·원장 상태와
  전체 건수·금액 불변 확인. `FOUND` 일치 화면은 이번 데이터로 재검증하지 못함

### DB timeout·동시성·부하

- `[로컬][티어 H · 직접 검토]` MariaDB 신규 연결의 `@@innodb_lock_wait_timeout=3` 확인
- `[로컬][티어 H · 직접 검토]` Hikari 연결 획득이 5초 안에 실패하는지 확인
- `[로컬][티어 H · 직접 검토]` 행 잠금과 장기 쿼리가 JPA lock 3초·query 5초 상한 안에서 종료되는지 확인
- `[로컬][티어 H · 직접 검토]` timeout 이후 lease 만료/해제로 다음 작업자가 인계하는지 확인
- `[로컬][티어 H · 직접 검토]` Redis·조건부 업데이트·비관적 락 좌석 선점 k6 테스트
  — 로컬 완료 2026-08-22, 3방식 × 3시나리오(동일 좌석 burst·지속 경합·분산) 측정,
  전 시나리오 성공 좌석당 1건·중복 선점 0·예상 밖 응답 0. 결과는 `docs/seat-hold-benchmark.md`
- `[로컬]` 동일 조건의 요청 수·동시 사용자·평균·p95/p99·성공률·실패 사유 비교
  — 로컬 완료 2026-08-22, `docs/seat-hold-benchmark.md`에 수치·해석·한계 기록
- `[로컬][티어 H · 직접 검토]` 환불 중복 요청이 중복 PG 취소로 이어지지 않는지 mock PG 호출 수 확인

### Docker·모니터링

- `[로컬]` `docker compose -f docker-compose.db.yml up -d`로 MariaDB·Redis 기동 및 health 확인
  — 로컬 완료 2026-08-21, MariaDB 11.4·Redis 8.10.1 healthy, Spring Boot 로그인 세션 저장 확인
- `[로컬]` `prod` 프로필로 실제 MariaDB·Redis 연결, 스키마 검증, 애플리케이션·관리 포트 분리 확인
  — 로컬 완료 2026-08-26, `prod` 활성화와 Hibernate `ddl-auto: validate` 기동 성공,
  애플리케이션 `8280`의 `/api/ping` 200·관리 포트 `9191`의 `/actuator/health` 200 `UP`,
  health 상세 정보 비공개 확인. `JWT_SECRET` 누락 실행은 JWT 키 생성 단계에서 종료되어 기동되지 않음
- `[로컬]` Redis AOF·named volume 재시작 데이터 유지 확인
  — 로컬 완료 2026-08-21, 컨테이너 강제 재생성 후 테스트 값 유지·테스트 키 제거
- `[로컬]` `docker compose -f docker-compose.monitoring.yml up -d`
- `[로컬]` Prometheus target UP과 Grafana datasource 연결 확인
- `[로컬]` Grafana dashboard 및 k6 실행 중 HTTP/JVM/Tomcat/HikariCP 지표 수집 확인
- `[사용자]` Docker Desktop 설치와 로컬 GUI 권한 승인

## 외부 Toss 실연동 검증

화면 결제 플로우와 Toss 테스트 환경이 준비된 뒤 실행한다. mock 테스트는 로컬 상태 분기를 보장하지만
실제 Toss 응답 필드, 결제창 동작, 결과 불명확 상황까지 보장하지 않는다.

### 정상 결제·환불

- `[외부][티어 H · 직접 검토]` ready 응답의 `clientKey`·`orderId`·`amount`와 결제창 표시 값 대조
- `[외부][사용자][티어 H · 직접 검토]` Toss 테스트 결제창 결제 승인
- `[외부][티어 H · 직접 검토]` success URL의 `paymentKey`·`orderId`·`amount`로 confirm 호출
- `[외부][티어 H · 직접 검토]` 결제 `APPROVED`, 예약·좌석 `RESERVED`, confirm `200` 종결
- `[외부][티어 H · 직접 검토]` 일시적 DB 오류 시 confirm `202`, `APPROVED + PAYMENT_PENDING` 유지 후 자동 복구
- `[외부][티어 H · 직접 검토]` `202` 화면이 실패나 재결제를 유도하지 않고 예약 상태를 폴링하는지 확인
- `[외부][티어 H · 직접 검토]` confirm/조회/cancel 응답의 금액·상태·카드·간편결제·영수증·승인시각 매핑
- `[외부][사용자][티어 H · 직접 검토]` 결제 후 환불 E2E와 사용자 화면 확인

### 조회 기반 복구·취소 멱등성

- `[외부][티어 H · 직접 검토]` Toss 조회 `DONE`이면 승인·예약·좌석을 정상 확정
- `[외부][티어 H · 직접 검토]` `ABORTED`·`EXPIRED`·`CANCELED`·충분히 오래된 `NOT_FOUND`의 실패 종결
- `[외부][티어 H · 직접 검토]` 조회 네트워크 오류/5xx에서 상태 유지와 다음 복구 이월
- `[외부][티어 H · 직접 검토]` `paymentKey`·`orderId`·`totalAmount` 불일치 시 자동 확정 금지와 실패 격리
- `[외부][티어 H · 직접 검토]` 이미 취소된 결제 재조회/재취소 시 로컬 `CANCELED` 안전 종결
- `[외부][티어 H · 직접 검토]` 자동·수동·다중 인스턴스 중복 취소가 Toss에서 동일 멱등 요청으로 처리되는지 확인
- `[외부]` 각 복구 결과의 `payment_failure` 타입과 해결 여부 확인

## 사용자 직접 확인

- `[사용자][티어 H · 직접 검토]` 인증·권한·결제·환불·동시성 변경 diff와 자동/로컬 검증 결과 검토
- `[사용자]` 실제 개인 PC와 공용 PC에서 로그인 상태 유지 선택의 사용성 확인
- `[사용자]` 실제 PC·모바일 앱 간 다중 기기 로그인 경험 확인
- `[사용자]` 브라우저 완전 종료·세션 복원 설정별 쿠키 체감 동작 확인
- `[사용자]` Toss가 요구하는 본인 인증·결제수단 입력과 결제/환불 화면 최종 확인
- `[사용자][티어 H · 직접 검토]` `CANCEL_FAILED` 자동 재시도 금지와 수동 재개 정책이 운영 흐름에 맞는지 결정
- `[사용자][티어 H · 직접 검토]` PG와 로컬 상태가 불일치하거나 결과가 불명확한 결제의 최종 운영 판단
