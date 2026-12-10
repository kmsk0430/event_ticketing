# 기능별 검증 체크리스트

기능 단위로 "무엇이 있고, 어떤 방식으로 검증할 수 있고, 지금까지 무엇으로 확인했고, 어떤 실패 케이스가
아직 남았는지"를 한 표에 모은 문서다. 항목 단위 실행 기록은 `docs/manual-verification.md`가 원본이고,
이 문서는 그 위에 얹는 기능 관점 요약이다. 두 문서가 어긋나면 `manual-verification.md`의 기록을 따른다.

작성 기준일 2026-09-07. 발견 결함 3건의 최신 수정·재검증 결과는 `direct-verification-20260907.md`의 마지막 절을 따른다. 근거는 테스트 클래스의 `@DisplayName`, `docs/manual-verification.md`의 완료 기록,
`docs/booking-e2e.md`, `docs/seat-hold-benchmark.md`, 설계 문서(`payment.md`, `reservation-flow.md`,
`payment-cancellation-recovery.md`, `payment-recovery-audit.md`, `admin-authorization.md`)다.
초기 테스트 대응은 DisplayName 이름 기준이며, 테스트 존재만 확인한 항목은 단언 확인이나 실행 통과를 뜻하지 않는다.
기존 ✅는 아래 과거 근거 범위에 한정한다. 이번 직접 실행 결과는 `manual-verification.md`의 2026-09-07 기록을 따른다.
테스트 존재·단언 확인·실행 통과·실제 환경 확인을 구분하며, 이름만 확인한 항목을 새로 완료 처리하지 않는다.

2026-09-07 직접 실행과 재개 결과는 `direct-verification-20260907.md`에 있다.
비활성 이벤트 선점 우회·CONFIRMING202 성공 안내·다중 앱 복구 중복 처리의 확인된 결함3건은 미해결이다.
아래 과거 테스트 근거가 이 결함의 해결을 의미하지 않는다.

## 표기

검증 방식(이 기능을 어디까지 자동으로 확인할 수 있는가):

- `자동`: 인프라 없이 Gradle 테스트로 반복 검증 가능
- `로컬`: 실제 MariaDB·Redis·실행 중인 앱·브라우저가 필요
- `외부`: Toss 테스트 환경과 네트워크가 필요
- `사용자`: 실기기 체감, 본인 인증, 운영 판단

상태:

- ✅ 검증됨(근거 있음) · 🟡 부분 검증 또는 근거 확인 필요 · ⬜ 미검증

`[H]`는 AGENTS.md 위험도 티어 H 영역이다.

---

## 1. 인증·회원

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 회원 가입·조회·수정·탈퇴 | 자동 | ✅ | `MemberServiceTest`, `MemberControllerTest` | 중복 loginId 409, DB unique 제약, 없는 회원 수정/삭제/조회 | 요청 검증 400(빈 필드·형식) 컨트롤러 테스트 없음 |
| 동일 loginId 동시 가입 `[H]` | 로컬 | ✅ | manual-verification 2026-08-21 (200/409, 최종 행 1) | 동시 요청 | — |
| 로그인·토큰 재발급·로그아웃 `[H]` | 자동 | ✅ | `AuthServiceTest`, `AuthControllerTest`, `RefreshSessionRotationTest`, `AccessTokenSessionCheckTest` | 비밀번호 불일치, 깨진 refresh, access로 재발급 시도, 세션 행 없음, 다른 회원의 세션 ID, 비활성 회원, 쿠키 없음 401, Bearer 형식 오류 | — |
| refresh 세션 DB 저장·세대 회전·재사용 감지 `[H]` | 자동+로컬 | ✅ | `RefreshSessionRotationTest`(H2 실DB 커밋), `AuthServiceTest`; 로컬 2026-12-07(Playwright 30항목, `manual-verification.md`) | 토큰 미저장, 재발급 시 같은 행 세대 증가, 유예 내 직전·현재 세대 혼합(여러 탭), 8개 동시 재발급, 유예 초과 직전 세대·2세대 이상 지난 토큰 재사용 시 세션 삭제 커밋과 최신 토큰 거절, 유예 안 끼어들기의 사후 감지, 만료 행 정리 | 유예 10초 안의 탈취는 즉시 감지되지 않음(설계상 수용), 실기기 탭 복원 체감(`사용자`) |
| 기기별 refresh 세션(다중 기기) `[H]` | 자동+로컬 | ✅ | `AuthServiceTest`, `RefreshSessionRotationTest`; 로컬 2026-08-21(세션 2개, 독립 재발급, 한쪽 로그아웃 후 다른 쪽 유지 — Redis 저장 시절 검증) | 한 세션 로그아웃이 다른 세션 미영향 | DB 저장 전환(2026-12-07) 후 로컬 재검증(`로컬`), 실기기 체감(`사용자`) |
| 탈퇴 회원 access token 차단 `[H]` | 자동+로컬 | ✅ | `AccessTokenSessionCheckTest`(실제 필터 체인·H2), `JwtAuthenticationFilterTest`, `MemberServiceTest`·`RefreshSessionRotationTest`(탈퇴 시 전체 세션 행 삭제); 로컬 2026-12-10(Redis 중지 상태에서 모든 기기 즉시 401) | 탈퇴 후 access/refresh 모두 거부, 세션 행이 남은 탈퇴 회원 거부, 탈퇴 커밋 전 재발급은 행 락 대기 후 거절 | — |
| 로그인 상태 유지(세션/30일 쿠키) | 자동 | ✅ | `AuthControllerTest`(Max-Age 유무) | — | 브라우저 재생성 후 쿠키 동작(`로컬`), 개인/공용 PC 체감(`사용자`) |
| access token의 DB 세션·회원 상태 확인(Redis 미사용) `[H]` | 자동+로컬 | ✅ | `AccessTokenSessionCheckTest`(Redis 대역 호출 0회 확인), `JwtAuthenticationFilterTest`, `SecurityConfigTest`; 로컬 2026-12-10(Redis 중지·일시정지, API 28 + 브라우저 8항목, `manual-verification.md`) | 로그아웃한 기기만 즉시 401, 리프레시 재사용으로 폐기된 세션의 access token 401, 세션 행 없는 토큰·다른 회원의 세션 ID 401, 관리자 역할 변경·버전 불일치 401, 세션 조회 실패 시 미인증 처리 | 인증 요청마다 DB 조회 1회의 부하 영향 미측정(`로컬`) |

## 2. 관리자 계정·권한

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 관리자 계정 생성·목록·권한 변경 `[H]` | 자동 | ✅ | `AdminAccountServiceTest`, `AdminAccountControllerTest` | 보유하지 않은 권한 부여 차단, 자기 권한 변경 불가 | 목록·감사 로그 조회 컨트롤러 테스트 없음 |
| 권한 변경 시 기존 토큰 즉시 무효화 `[H]` | 자동 | ✅ | `AdminAccountServiceTest`(tokenVersion 증가), `JwtAuthenticationFilterTest`(구버전 토큰 거부) | — | `manual-verification.md` L35가 미표기 상태. 위 두 테스트로 표기 가능 |
| `/admin/**` 경로·세부 권한 매트릭스 `[H]` | 자동 | ✅ | `SecurityConfigTest` 20건 | 비로그인 401, 일반 사용자 403, 권한 없는 관리자 403(이벤트·좌석·복구 조회/실행·원장·매출·대사) | `REFUND_MANAGE`는 정의만 있고 미사용. 관리자 조회 4개(`GET /admin/venues` 등)는 역할만 검사(의도된 설계) |
| 감사 로그 기록 | 자동 | 🟡 | 컨트롤러 테스트에서 "감사 로그 포함" 확인(계정·가격·복구) | — | 감사 로그 내용(before/after/reason) 단언은 로컬 2026-08-21 수동 개입 검증에서만 확인 |

## 3. 카탈로그(공연장·좌석·이벤트·회차)

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 공연장·좌석 단건/일괄 생성·수정·비활성화 | 자동 | ✅ | `VenueAdminServiceTest`, `VenueAdminControllerTest` | 없는 공연장, 중복 좌석, 잘못된 벌크 범위, 활성 이벤트 있는 공연장 비활성화 불가 | 컨트롤러 400 검증 케이스 없음 |
| 이벤트·회차 생성·수정·비활성화 | 자동 | ✅ | `EventAdminServiceTest`, `EventAdminControllerTest` | 없는 이벤트, 종료<시작, 회차 생성 후 공연장 변경 불가, 예약 이력 있는 회차/이벤트 변경 불가 | 컨트롤러 400 검증 케이스 없음 |
| 회차 생성 시 좌석 자동 복사 | 자동 | ✅ | `EventAdminServiceTest` | — | 대량 좌석(5,120석) 생성 시간은 시드 스크립트로만 경험 |
| 회차 좌석 가격 관리(구역·개별, AVAILABLE만) | 자동 | ✅ | `ScheduleSeatAdminServiceTest`, `ScheduleSeatAdminControllerTest` | 없는 구역/좌석, AVAILABLE 아닌 좌석 거절, 0 이하 가격 400, 생성 예외 응답 | — |
| 공개 조회(이벤트·회차·좌석) | 자동 | ✅ | `EventQueryServiceTest`, `EventControllerTest` | 없는 이벤트/회차 조회 실패 | 비활성 상품 공개 조회 차단 테스트가 DisplayName에 없음(todo.md에는 구현 완료) |
| 이벤트·회차·좌석 생성과 조회(실제 DB) | 로컬 | ✅ | 직접 검증2026-09-07: 공연장3·이벤트4·회차7, 재개 공연장7·이벤트9·회차12 | 활성 좌석만 복사, 비활성 회차 조회·선점400 | 상위 이벤트 비활성 경로 수정, 재검증 좌석/선점400·ready 자동 테스트 |

## 4. 좌석 선점·예약 `[H]`

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| Redis SETNX + DB 조건부 업데이트 선점 | 자동+로컬 | ✅ | `ReservationServiceRedisTest`, `ReservationServiceTest`, `ReservationControllerTest` | 키 선점됨, DB 0건 시 키 삭제, 없는 회원/회차, 이미 선점된 좌석 | — |
| 동일 좌석 동시 선점 1명 성공 | 자동(performance 태그)+로컬 k6 | ✅ | `ReservationConcurrencyTest`(`performanceTest` 태스크), k6 2026-08-22(3방식×3시나리오, 500~15,000 VU 모두 성공 1·중복 0) | 경합 | `ReservationConcurrencyTest`는 기본 `test`에서 제외됨을 인지 |
| 비교용 선점 API(조건부·비관적) profile 분리 | 자동 | ✅ | `ReservationExperimentControllerTest`, `ReservationExperimentControllerProfileTest` | 운영 프로필 미등록 | — |
| Redis-DB 불일치 복구 경로 | 로컬 | ✅ | manual-verification 2026-09-04(DB HOLD·키 없음 → 409·키 누수 0 / 고아 키 → TTL까지 차단 후 200) | 두 방향 모두 | 능동 보정 배치는 의도적 미구현(`reservation-flow.md` 4장) |
| 커밋 후 Redis 키 삭제·롤백 시 유지 | 자동 | ✅ | `ReservationHoldKeyManagerTest`, `ReservationServiceRedisTest` | 롤백 시 미삭제, 삭제 실패가 DB 결과 미변경 | — |
| HOLD 만료 스케줄러 | 자동+로컬 | ✅ | `ReservationExpireSchedulerTest`; 로컬 2026-09-04(24초 내 EXPIRED·AVAILABLE·키 삭제) | 빈 배치 중단, 최대 10배치, 배치 100 | READY 결제 취소 단언이 DisplayName에 없음. 배치 단위 트랜잭션 분리(감사 C2)는 미구현으로 보임, 확인 필요 |
| 결제 전 HOLD 취소 | 자동+E2E | ✅ | `ReservationServiceTest`, Playwright 시나리오 5(취소 후 CANCELED·Redis 해제) | RESERVED 취소 불가, PAYMENT_PENDING 취소 409, 타인 예약, 만료 예약 취소 불가 | `manual-verification.md` L103(로컬)는 미표기. E2E 결과로 표기 가능 |
| PAYMENT_PENDING 보호(만료·취소 차단) | 자동 | ✅ | `ReservationServiceTest`(선점 시간 지나도 PAYMENT_PENDING 확정) | PAYMENT_PENDING 일반 취소 차단 | 만료 스케줄러 쿼리가 HOLD만 고르는 것은 쿼리 조건으로 보장, 별도 테스트 없음 |
| 내 예약 목록·상세 | 자동 | ✅ | `ReservationServiceTest`, `ReservationControllerTest` | 타인 예약 상세 실패 | — |
| 서버 기준 금액(클라이언트 금액 미신뢰) | 자동 | ✅ | `PaymentServiceTest`(금액 다르면 승인 전 실패) | 금액 변조 | — |
| 만료된 예약에 ready/confirm 시도 | 자동 | 🟡 | 설계상 차단(`reservation-flow.md` 4장) | — | DisplayName에 대응 테스트가 보이지 않음. 확인 후 없으면 추가 |

## 5. 결제 준비·승인 `[H]`

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| ready 멱등(기존 READY 재반환) | 자동 | ✅ | `PaymentServiceTest` | 승인 단계 진행된 예약 거절, 금액 다른 READY 재사용 안 함 | — |
| 동일 예약 동시 ready | 자동 | ✅ | `PaymentReadyConcurrencyTest` | 경합 | — |
| confirm: CONFIRMING·PAYMENT_PENDING 전환 후 승인·확정 | 자동+E2E | ✅ | `PaymentTransactionServiceTest`, `PaymentServiceTest`, Playwright 시나리오 6 | paymentKey 불일치 거절, 금액 불일치 승인 전 실패 | 실제 Toss 승인(`외부`) 미실행 |
| confirm 멱등(APPROVED 재요청·CONFIRMING 재요청) | 자동 | ✅ | `PaymentServiceTest`, `PaymentTransactionServiceTest` | 즉시 재조회 NOT_FOUND 시 상태 유지 | — |
| PG timeout·결과 불명확 시 성급한 실패 금지 | 자동 | ✅ | `PaymentServiceTest`(승인·조회 불명확 → CONFIRMING 유지), `PaymentCancellationGatewayServiceTest` | timeout, UNKNOWN | 실제 네트워크 timeout·5xx 브라우저 E2E는 미보장(`booking-e2e.md`) |
| 승인 실패 명확 시 CONFIRM_FAILED + HOLD 복원 | 자동 | ✅ | `PaymentRecoveryServiceTest`(PG에 없으면 승인 실패 처리), `ReservationServiceTest`(confirm 실패 마무리) | ABORTED/EXPIRED/NOT_FOUND | Toss 실응답으로는 미확인(`외부`) |
| 200/202 응답 분리 | 자동+E2E | ✅ | `PaymentControllerTest`(202 두 경로) | — | 202 화면 폴링의 장애 주입 E2E 없음 |
| `TossPaymentClient` 응답 매핑·오류 변환 | 자동 | 🟡 | `TossPaymentClientTest`(취소 응답 매핑 1건) | — | 승인·조회 응답 매핑, 4xx/5xx/timeout → 불명확 예외 변환(감사 F4) 테스트 없음. 자동으로 추가 가능 |

## 6. 승인 후 확정 실패·보상 취소 `[H]`

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 실패 분류 단일화(transient/permanent) | 자동 | ✅ | `PaymentFailureClassifierTest` | 락 경합·timeout=일시, 재시도 동일=영구 | — |
| transient 확정 실패 → APPROVED 유지·복구 위임 | 자동 | ✅ | `PaymentServiceTest`, `PaymentRecoveryServiceTest` | 일시 장애 상태 유지+실패 이력 | 즉시 재시도 3회 소진 경로의 시간 예산(감사 C6) 미실측 |
| permanent 확정 실패 → 보상 취소 | 자동 | ✅ | `PaymentServiceTest`(확정 실패 시 보상 취소), `ReservationServiceTest`(보상 취소 마무리) | 보상 취소 timeout → CANCELING 복구 위임 | — |
| cancellationType 분기(USER_REFUND/FULFILLMENT_COMPENSATION) | 자동 | ✅ | `PaymentRecoveryServiceTest`(보상 취소 목적 분기), `ReservationServiceTest`(만료 예약 좌석 미접촉) | 이미 만료된 예약 | `manual-verification.md` L44 미표기. 표기 가능 |
| 확정 멱등(이미 RESERVED) | 자동 | ✅ | `ReservationServiceTest` 재호출 멱등 | 순차 재호출 | 예약 확정 동시 재진입은 별도 확인 필요. `PaymentLedgerIntegrationTest`는 결제 승인 원장 중복 방지 근거 |
| 확정 재시도 상한 → manualReviewRequired | 자동 | ✅ | `PaymentTest`(APPROVED 한도 도달 시 사람 개입 대기) | — | — |
| `COMPENSATION_PENDING` 예약 상태 | — | ⬜ | `payment-cancellation-recovery.md`의 설계 목표 | — | 현재 예약 상태 목록에 없음. 미구현 설계로 보이며, 문서에 상태 표기 필요 |
| 락 순서 통일(Reservation→Payment→ScheduleSeat) | 자동 | ⬜ | 감사 C1에서 역전 지적 | — | 통일 여부·데드락 회귀 테스트 없음. 코드 확인 필요 |

## 7. 환불·CANCEL_FAILED `[H]`

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 환불: PG 취소 후 한 트랜잭션 마무리 | 자동+E2E | ✅ | `PaymentServiceTest`, `ReservationServiceTest`, Playwright 시나리오 6 | RESERVED 아닌 예약 거절, APPROVED 없음 | 실제 Toss 취소 성공(`외부`, L58) 미실행. 로컬 2026-08-21은 Toss 404 → CANCEL_FAILED 경로만 확인 |
| 환불 멱등(CANCELING 202·CANCELED 200) | 자동 | ✅ | `PaymentServiceTest`, `PaymentTransactionServiceTest` | CANCELING 재요청 PG 미호출 | mock PG 호출 수 로컬 확인(L139) 미표기 |
| 취소 응답 대조(200이어도 CANCELED 아니면 거절) | 자동 | ✅ | `PaymentCancellationGatewayServiceTest` | PARTIAL, 주문 정보 불일치 | — |
| timeout 후 조회 기반 종결·동일 멱등키 재취소 | 자동 | ✅ | `PaymentCancellationGatewayServiceTest`, `PaymentTest`(재개 후 멱등키 유지) | 조회도 불명확 | Toss가 동일 Idempotency-Key를 실제로 멱등 처리하는지(`외부`, L179) 미확인 |
| PG 취소 실패 → CANCEL_FAILED + 실패 이력, 좌석 유지 | 자동+로컬 | ✅ | `PaymentServiceTest`; 로컬 2026-08-21(Toss 404) | — | — |
| CANCEL_FAILED 수동 재개(resume-cancel) | 자동 | ✅ | `PaymentTransactionServiceTest`, `PaymentRecoveryControllerTest` | 멱등키 없는 과거 데이터 거절, 자동 재취소 금지 | 실제 재개 성공(`외부`) 미실행 |
| PG 취소 성공 후 로컬 마무리 실패 → CANCELING 복구 | 자동 | ✅ | `PaymentServiceTest` | — | 실제 DB 장애 주입은 없음 |

## 8. 자동 복구·claim `[H]`

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| CONFIRMING/APPROVED/CANCELING 복구 분기 | 자동 | ✅ | `PaymentRecoveryServiceTest` 17건 | 조회 실패·timeout·UNKNOWN, PG 없음, 확정 불가 → 보상 취소, 재취소 실패 | 로컬 실시간 관찰(L113)은 미표기 |
| 복구 대상 선택(나이 가드·백오프·manualReview 제외, APPROVED 확정 복구만 PAYMENT_PENDING 제한) | 자동 | ✅ | `PaymentRepositoryTest`(정상 완료 100건 앞에 있어도 선택) | 감사 F1 기아 | `recoveryRetryCount`·`nextRecoveryAt` 실제 시간 변화(L114, L115)는 로컬 미표기 |
| 백오프·상한·이탈 | 자동 | ✅ | `PaymentTest` | CANCELING→CANCEL_FAILED, CONFIRMING/APPROVED→수동 검토 | 감사 §7 "CANCELING 이탈 시 manualReviewRequired 미설정" 반영 여부 확인 필요 |
| 30초 lease·UUID token claim | 자동+로컬 | 🟡 | `PaymentTest`, `PaymentRecoveryClaimConcurrencyTest`; 직접 검증2026-09-07 | 유효 lease 차단·만료 후 인계 확인 | 기존 결제14 결함 수정. 결제16/17 두 앱 실패·성공 단일 처리 확인, 장시간 lease 경계는 별도 |
| 다른 작업자 claim 건 미처리·배치 격리 | 자동 | ✅ | `PaymentRecoveryServiceTest` | 한 건 실패가 배치 중단 안 함 | — |
| 복구 성공 시 미해결 payment_failure 종결 | 자동 | 🟡 | 설계(`payment.md`) | — | DisplayName에 직접 대응이 없음(L48). 테스트 내용 확인 후 없으면 추가 |
| FULFILLMENT_FAILED 고아 편입 | — | 제거 | 2026-09-07 워크리스트 삭제 | 감사 A1 | 확정 실패와 CANCELING 전환이 한 트랜잭션이라 고아 상태가 생기지 않는다. 운영 전이라 과거 데이터 호환 경로도 불필요 |
| 스케줄러 4종 순차·예외 격리 | 자동 | 🟡 | 구조는 코드에 있음(`PaymentRecoveryScheduler`) | — | 스케줄러 클래스 자체 테스트 없음(서비스 단위만) |

## 9. 수동 개입·운영 조회·대사

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| sync-confirming / retry-finalize / manual-refund | 자동+로컬 | ✅ | `PaymentManualActionServiceTest` 16건, `PaymentRecoveryControllerTest`; 로컬 2026-08-21(실제 Toss 조회 DONE, 취소 404) | PG 불명확 무변경, 금액 불일치 거절, RESERVED 수동 환불 거절, 사유 없음 400, 403 | 수동 환불의 실제 Toss 취소 성공(`외부`, L58) |
| 복구 대상·실패 이력·수동 검토 목록 조회 | 자동 | ✅ | `PaymentRecoveryControllerTest` | 음수 minAgeSeconds 400(감사 B3), 일반 사용자 경로 404 | 응답 필드(`recoveryRetryCount` 등, L50) 단언 여부 확인 필요 |
| gateway-comparison(조회 전용 대조) | 자동+로컬 | ✅ | `PaymentRecoveryQueryServiceTest`; 로컬 2026-08-21(FOUND 3필드 일치, 가짜 키 NOT_FOUND, 상태 불변) | 금액 불일치, NOT_FOUND, timeout에도 로컬 응답, paymentKey 없음, 비대상 400 | — |
| 단건 대사 `PAYMENT_RECONCILIATION_VIEW` | 자동+로컬 | 🟡 | `PaymentReconciliationControllerTest` 1건; 로컬 2026-08-26 | 로컬은 NOT_FOUND 경로만 | FOUND 일치 화면 재검증 못 함(문서에 한계 명시) |

## 10. 원장·매출

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 승인·환불 원장 동일 트랜잭션·중복 방지 | 자동+로컬 | ✅ | `PaymentLedgerIntegrationTest`; 재개 검증 결제15 동시 환불2건200/202·재요청200 후 승인/환불 각1건 | 단일 앱 재실행·동시 요청 중복 방지 | PG 호출 횟수·다중 앱 성공 종결·원장 저장 실패 주입은 미확인 |
| 원장 저장 실패 시 상태 전이 롤백 | 자동 | 🟡 | 설계(`payment.md`) | — | 직접 테스트 없음 |
| 매출 집계(이벤트·회차·수단, 승인−환불) | 자동 | ✅ | `SalesAggregationServiceTest` | 시작일>종료일 거절 | 기간 경계(종료일 다음날 00:00 미만) 포함 여부 테스트 없음 |
| 원장·매출 조회 API 권한 | 자동 | ✅ | `SecurityConfigTest` | 권한 없음 403 | — |

## 11. 모니터링·운영·아키텍처

| 기능 | 방식 | 상태 | 정상 경로 근거 | 실패 케이스 커버 | 남은 실패 케이스 |
|---|---|---|---|---|---|
| 결제 메트릭 프리등록·태그 분리 | 자동 | ✅ | `PaymentMetricsTest` | 0 노출 | 감사 C4(보상 취소 지표 "시도" 표기) 반영 여부 확인 |
| Actuator 노출·접근 제어 | 자동+로컬 | ✅ | `SecurityConfigTest`; prod 로컬 2026-08-26(관리 포트 분리, health UP) | metrics 401 | Prometheus target UP·Grafana(L151~152) 미표기 |
| prod 프로필 안전 기본값 | 자동+로컬 | ✅ | `ProdConfigurationTest`; 로컬 2026-08-26(JWT_SECRET 누락 시 기동 실패) | 비밀값 미주입 | — |
| DB timeout 상한(lock 3s·query 5s·Hikari 5s) | 로컬 | 🟡 | 재개 검증2026-09-07: 실제 행 잠금 선점 API3,038ms 후500·MariaDB1205 | 실패 후 AVAILABLE·Redis 키0, 잠금 해제 후 선점200 | JPA 비관적 조회·일반 query5초·Hikari 고갈5초 미실행 |
| 행위자 패키지 경계(admin/user/core) | 자동 | ✅ | `ActorBoundaryArchTest` | — | — |
| enum VARCHAR 매핑 강제 | 자동 | ✅ | `EnumVarcharMappingTest`, `EnumNameConverterTest` | — | — |
| REST Docs 생성 | 자동 | ✅ | `FrontendApiDocumentationTest`(400/401/409 스니펫 포함) | — | 문서와 API 계약 정적 대조(L68)는 사람이 하는 일 |
| Docker DB·Redis 기동, AOF 유지 | 로컬 | ✅ | 2026-08-21 | 컨테이너 재생성 후 데이터 유지 | — |

## 12. 브라우저 E2E(프론트 포함)

| 시나리오 | 방식 | 상태 | 근거 |
|---|---|---|---|
| 보호 화면 로그인 후 원래 경로 복귀 | 로컬(Playwright) | ✅ | `booking-e2e.md` 2026-09-03 |
| 동일 좌석 경합 409 처리 | 로컬 | ✅ | 같은 문서 |
| 잘못된 success 콜백의 confirm 차단 | 로컬 | ✅ | 같은 문서 |
| HOLD 예약 취소 → CANCELED·Redis 해제 | 로컬 | ✅ | 같은 문서 |
| 선점→ready→confirm→RESERVED→refund→REFUNDED 전체 흐름 | 로컬(PG 대역) | ✅ | 같은 문서 |
| 실제 Toss 결제창 승인·환불 | 외부+사용자 | ⬜ | 14단계 절차 문서화, 미실행 |
| 결제창 복귀 후 refresh cookie 세션 복구 | 외부 | ⬜ | 자동 E2E 미보장 항목 |
| Toss timeout·5xx 브라우저 E2E | 외부 | ⬜ | 자동 E2E 미보장 항목 |
| 202 이후 폴링 장애 주입 | 로컬 | 🟡 | 직접 검증2026-09-07: CONFIRMING202 및 NOT_FOUND 실패 종결 후 성공 안내 잔류, 문제2 수정 후 화면 회귀 테스트 통과. 네트워크 장애 자체는 미주입 |

---

## 13. 남은 일 정리

### 13.1 `manual-verification.md`에 표기만 옮기면 되는 항목(테스트 이미 존재)

아래는 DisplayName 기준으로 대응 테스트가 확인된다. 각 테스트를 한 번 열어 단언을 확인한 뒤 `자동 완료`로 표기한다.

| 문서 줄 | 항목 | 대응 테스트 |
|---|---|---|
| L24 | 회원 가입·로그인·재발급·로그아웃 성공/실패 API | `AuthControllerTest`, `AuthServiceTest`, `MemberControllerTest` |
| L35 | 권한 변경 전 access token 즉시 거부 | `AdminAccountServiceTest`, `JwtAuthenticationFilterTest` |
| L43 | 상태 전이·허용되지 않은 전이 거부 | `PaymentTransactionServiceTest`, `PaymentTest`, `ReservationServiceTest` |
| L44 | CANCELING 복구의 cancellationType 분기 | `PaymentRecoveryServiceTest`, `ReservationServiceTest` |
| L45 | 승인·환불·취소 재요청 멱등 | `PaymentServiceTest`, `PaymentTransactionServiceTest` |
| L46 | PG timeout·불명확 시 성급한 종결 금지 | `PaymentServiceTest`, `PaymentCancellationGatewayServiceTest`, `PaymentRecoveryServiceTest` |
| L47 | 백오프·상한·manualReviewRequired 이탈 | `PaymentTest`, `PaymentRepositoryTest` |
| L49 | lease/token 소유권·동시 claim | `PaymentTest`, `PaymentRecoveryClaimConcurrencyTest` |
| L60 | REST Docs 생성 | `FrontendApiDocumentationTest` |
| L103 | 결제 전 예약 취소와 좌석 해제(로컬) | Playwright 시나리오 5(`booking-e2e.md`) |

확인이 더 필요한 것: L48(복구 성공 시 failure 종결), L50(복구 대상 응답 필드). 대응 DisplayName이 없어 테스트 본문을 봐야 한다.

### 13.2 자동 테스트로 추가할 실패 케이스(인프라 불필요)

1. `TossPaymentClient` 승인·조회 응답 매핑과 4xx/5xx/timeout → 결과 불명확 예외 변환. 지금은 취소 매핑 1건만 있다.
2. 만료된 예약(`holdExpiredAt` 경과, 아직 HOLD)에 ready·confirm 시도 시 거절.
3. 만료 스케줄러가 연결된 READY 결제를 CANCELED로 바꾸는지 단언.
4. 복구 성공 시 미해결 `payment_failure`가 resolved로 닫히는지(테스트 없으면).
5. 매출 집계 기간 경계(종료일 당일 23:59 포함, 다음날 00:00 제외).
6. 환불 원장 중복 방지(승인 원장과 동일 수준).
7. 관리자·이벤트·공연장 컨트롤러의 요청 검증 400 케이스.
8. 비활성 상품(이벤트·회차·좌석) 공개 조회 차단과 선점 거절.
9. `PaymentRecoveryScheduler` 자체: 한 배치 예외가 다음 배치와 스레드를 죽이지 않는지.

### 13.3 로컬 실행으로 닫을 항목(우선순위 순)

1. 자동 스케줄러와 관리자 수동 복구 동시 실행 시 중복 종결·상태 역전 방지(L116). 면접 가치 높음.
2. 다중 인스턴스에서 동일 복구 대상의 단일 lease 소유자(L117). 앱 두 개를 다른 포트로 띄우면 된다.
3. 반복 실패 시 `recoveryRetryCount`·`nextRecoveryAt` 실제 변화와 상한 이탈(L114, L115). PG 대역을 실패로 고정하면 관찰 가능.
4. DB timeout 상한 3종(L130~L132)과 timeout 후 lease 인계(L133).
5. 환불 중복 요청의 PG 호출 수(L139).
6. Prometheus·Grafana 수집(L151~L153). 모니터링 컨테이너는 이미 떠 있음.
7. 이벤트·회차·좌석 생성과 조회(L92), 브라우저 쿠키 동작(L83).

### 13.4 외부(Toss 테스트 환경) — 16건, 전부 미실행

`booking-e2e.md`의 14단계는 정상 결제·일반 환불 흐름을 검증한다. L167~L168의 장애 주입·202 폴링은 별도 시나리오가 필요하다. L58의 관리자 수동 환불은 manualReviewRequired 대상과 미확정 예약을 별도로 준비해야 하며 정상 RESERVED 예약은 거절된다. L174~L180(조회 기반 복구·취소 멱등성 7건)는 상태를 인위로 만들어야 해서 별도 세션이 필요하다. 사용자 결제 인증이 필요한 단계는 결제수단 선택과 인증 두 곳뿐이다.

### 13.5 사용자 판단 — 8건

실기기 체감 4건(L185~L188)과 운영 정책 결정 2건(L189, L190), diff 검토(L184), Docker Desktop(L154). 포트폴리오 완성도에 직접 영향은 없고, L189·L190는 면접에서 "운영자라면 어떻게 판단하겠나"로 물을 수 있는 지점이라 답을 준비해두는 편이 좋다.

### 13.6 설계 문서와 구현의 어긋남 후보(코드 확인 필요)

- `COMPENSATION_PENDING` 예약 상태: `payment-cancellation-recovery.md`는 목표 설계로 적었으나 현재 상태 목록에 없다. 미구현이면 문서에 "미구현" 표기.
- 락 순서 통일(Reservation→Payment→ScheduleSeat, 감사 C1)과 만료 스케줄러 배치 단위 트랜잭션(감사 C2): 반영 여부 미확인.
- CANCELING 상한 이탈 시 `manualReviewRequired` 설정(감사 §7): 반영 여부 미확인.
- `REFUND_MANAGE` 권한: 정의만 있고 어떤 matcher에도 쓰이지 않는다. `admin-authorization.md`에 향후 관리자 수동 환불용으로 문서화되어 있다. 유지 여부는 후속 정책 결정이다.
