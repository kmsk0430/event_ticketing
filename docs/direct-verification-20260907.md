# 2026-09-07 실제 기능 검증 중간 결과

첫 실행은 사용자 요청에 따라 중단했다. 이후 같은 날 테스트 재개 요청으로 아래 「재개 실행 결과」를 추가했다.
**전체 기능 검증 완료 보고서가 아니다.** 발견 문제의 최신 수정·재검증 상태는 맨 아래 「3건 수정 후 재검증」을 따른다.
실행 시간은 대략 11:24~11:41 KST. 기존 자동 테스트를 실행해 대신하지 않고 Playwright Chromium 화면 조작,
실제 HTTP API 호출, MariaDB·Redis 조회와 제한된 상태 주입으로 확인했다. 백엔드 실행을 위해 `bootJar -x test`만 실행했다.

## 환경과 결과 해석

- 백엔드: 현재 소스로 빌드한 Spring Boot, 실제 로컬 MariaDB·Redis.
- 기본 검증: `local,e2e`, API `http://localhost:8180/api`, 화면 `http://localhost:3101`.
- 다중 인스턴스: 동일 DB·Redis에 연결한 `local,e2e` API `http://localhost:8080/api`.
- 이 두 인스턴스는 외부 Toss 호출만 `E2ePaymentGateway`로 대체한다. **Toss 실제 승인·환불 검증은 아니다.** PG 대역의 승인 내역은 인스턴스 메모리마다 별개다.
- 고정 계정 `local_user`, `local_super_admin` 사용. 이번 작업에서 신규 회원·관리자 계정을 만들거나 탈퇴시키지 않았다.
- 공유 DB에 다른 검증 작업의 데이터도 추가되는 것을 관찰했다. 전체 건수 증가를 이번 작업의 결과로 해석하지 않고 아래 ID로 구분했다.
- `확인됨`: 실제 화면·응답·저장소 또는 명시한 코드를 직접 확인. `메커니즘 확인`: 코드 경로만 확인, 실제 파급은 미재현.
- 아래 실행 결과의 근거 위치는 이 문서의 항목과 명시한 ID·응답이다. 원시 자료 일부는 `/tmp/event-verification-20260907/`에 있다. 임시 경로라 영구 보존을 보장하지 않는다.

## 발견한 문제 — 직접 확인 권장

### 1. 비활성 이벤트의 회차 ID로 좌석 조회·선점·결제 준비 가능 [H]

**확인됨.** 관리자 화면에서 이벤트 8을 비활성화한 뒤 DB `event.id=8, active=0`을 확인했다.

| 요청 | 실제 결과 |
|---|---|
| `GET /events/8` | 400, `Event not found.` |
| `GET /event-schedules/11` | 400, `Event not found.` |
| `GET /event-schedules/11/seats` | 200, 좌석 목록 반환 |
| `POST /reservations/hold`, 회차 11·좌석 25654 | 200, 예약 16 HOLD 생성 |
| `POST /payments/toss/ready`, 예약 16 | 200, 결제 8 READY·10,000원 |

처음 비활성화 버튼 클릭 직후의 200 응답은 비동기 반영 전일 수 있어 판단 근거에서 제외했다.
위 결과는 비활성화 반영 후 상세 조회 400과 DB active=0을 확인한 시점의 재요청이다.

코드 근거:
- `src/main/java/com/eventticketing/user/service/ReservationService.java:51`: 선점 진입에서 회차 자신의 active만 검사한다.
- `src/main/java/com/eventticketing/user/service/ScheduleSeatQueryService.java:20`: 좌석 조회도 회차 자신의 active만 검사한다.
- `src/main/java/com/eventticketing/user/service/EventQueryService.java:57`: 회차 상세는 상위 이벤트 활성 여부까지 검사한다.

문서의 “비활성 상품 공개 조회·선점 차단” 완료 범위를 정정해야 한다. 이번에 실제 확인한 파급은 선점과 결제 준비까지이며,
비활성 이벤트 결제의 승인까지 실행하지는 않았다. 코드 수정은 하지 않았다.

### 2. 승인 불명확 202 화면이 결제 완료로 안내 [H]

**확인됨.** 예약 15·결제 7에 `PAYMENT_PENDING / CONFIRMING`과 PG 대역에 없는 paymentKey를 주입했다.
실제 success 화면의 confirm 응답은 202, 예약 조회 폴링은 반복 200이었다.
그런데 화면은 “결제가 완료되었습니다. 예약을 확정하는 중입니다”라고 표시했다.
폴링 대기 시간이 지난 뒤에도 “결제는 정상 처리되었습니다 … 잠시 뒤 내 예약에 반영됩니다”라고 표시했다.

이후 결제 updated_at을 11분 과거로 옮겨 실제 스케줄러가 처리하도록 했다.
11:34:15 무렵 PG NOT_FOUND에 따라 결제는 `CONFIRM_FAILED`, 예약은 이후 `EXPIRED`가 되었지만,
이미 폴링이 끝난 화면에는 정상 처리 안내가 남았다.

- 근거: `../event_ticketing_frontend/src/app/(protected)/payments/toss/success/success-client.tsx:102` 및 `:114`.
- 이미지: `/tmp/event-verification-20260907/pending-202.png`, `confirm-failed-ui.png`.
- 승인 대기와 승인 후 예약 확정 대기를 구분해야 한다. 이번 검증에서는 네트워크 timeout 자체를 주입한 것은 아니다.

### 3. 두 인스턴스의 같은 복구 대상 중복 처리와 재시도 수 유실 [H]

**확인됨.** 결제 14의 `CANCELING` 실패 복구를 8180·8080 두 앱에 동시에 요청했다.
실행 직전 `next_recovery_at`만 과거로 이동했고, 재시도 수는 3이었다.

- 두 응답 모두 HTTP 200, 각각 `scanned=1, recovered=0, failed=1`.
- 첫 앱 로그: 11:38:01.855, 두 번째 앱 로그: 11:38:01.862, 모두 결제 14 복구 실패 기록.
- 실행 직후 DB: `recovery_retry_count=4`, `next_recovery_at=11:46:01.868977`, token NULL.
- 두 번 처리됐지만 카운터는 3→4로 한 번만 증가했다.

`PaymentRepository.findByIdForUpdate`(당시 이름 `findById`)에는 비관적 락이 있으므로 “락이 없다”는 설명은 틀리다.
조회 시점의 영속성 컨텍스트·OSIV, claim 재조회와 백오프 갱신의 관계는 추가 분석이 필요하다.

코드 대조 위치:
- `src/main/java/com/eventticketing/core/payment/PaymentRepository.java:109`
- `src/main/java/com/eventticketing/core/payment/PaymentTransactionService.java:193`, `:223`
- `src/main/java/com/eventticketing/core/payment/recovery/PaymentRecoveryService.java:340`

처음 두 번의 동시 요청은 스케줄러가 먼저 처리했거나 유효 lease에 막혀 양쪽 scanned=0이었다.
그 결과를 단일 claim 성공 근거로 삼지 않았다. 위 11:38 실행이 실제 중복 처리 근거다.
**실제 중복 환불·금전 피해는 재현하지 않았다.** PG 대역은 없는 키로 실패하도록 구성했고,
실제 Toss의 고정 멱등키 방어는 이번 검증 범위에 없다. claim 항목을 완료로 표시하면 안 된다.

## 정상 동작을 직접 확인한 항목

아래는 모두 이번 로컬 실행에서 확인됨. 개별 실패 경계를 전부 검증했다는 의미는 아니다.

| 영역 | 실행과 결과 |
|---|---|
| 로그인·보호 화면 | 잘못된 비밀번호 401·화면 오류 안내. 정상 로그인 후 원래 `/me/reservations` 복귀 |
| 다중 세션 | 독립 컨텍스트 2개 로그인·재발급 각각 200. 한쪽 로그아웃 200 후 기존 access/refresh 401, 다른 쪽 access/refresh 200 |
| 쿠키 | rememberMe 미선택 expires=-1, 선택 시 약 30일. HttpOnly·SameSite=Lax 확인. 실제 브라우저 완전 종료·복원은 미검증 |
| 회원·관리자 요청 검증 | 중복 local_user 가입 409, 빈 회원·관리자 생성 요청 400, 최고 관리자 자기 권한 변경 400 |
| 권한·소유권 | 일반 사용자 관리자 조회/복구 실행 403, 비로그인 원장 조회 401, 타인 예약·결제 상세 400로 거절 |
| 카탈로그 생성 | 공연장 3, 좌석 20개 일괄 생성, 이벤트 4, 회차 7 생성 모두 200. DB 회차 좌석 20개·사용자 좌석맵 20개 표시 |
| 관리자 화면 수정 | 공연장 3 주소 수정. 이벤트 8 제목 수정·비활성화 UI 실행 및 DB 반영 |
| 카탈로그 제한 | 빈 공연장·이벤트 요청 400, 종료<시작 400, 중복 좌석 400, 역전된 벌크 번호 범위 400 |
| 이력 보호 | 활성 이벤트 있는 공연장 비활성화 409, 예약 이력 있는 회차 7 비활성화 409, 회차 생성 후 이벤트 공연장 변경 409 |
| 가격 | HOLD 좌석 개별 가격 변경 409, 0원 요청 400. UI 구역 가격 변경으로 19석 12,000원 반영·HOLD 1석 제외. 감사 로그 updated=19, skipped=1 |
| 선점 | 브라우저 선점 예약 12: DB HOLD·좌석 HOLD·Redis 키 존재 |
| 동시 선점 | 독립 브라우저 2개가 회차 7·좌석 25613 동시 선점: 200/409, 승자 예약 13. 패자 화면에 선점 불가·좌석 재확인 안내 |
| HOLD 취소 | 내 예약 화면에서 예약 13 취소 200 CANCELED |
| ready 멱등·금액 | 예약 12 ready 반복 호출이 같은 결제 5·orderId 반환. 금액 1원 confirm은 400·금액 불일치 |
| 승인·재요청 | success 화면 confirm 200, 예약 12 RESERVED·좌석 RESERVED·결제 5 APPROVED·승인 원장 1건·Redis 키 0. confirm 재요청 200 |
| 예약 취소 제한 | RESERVED 예약 12 일반 취소 409, PAYMENT_PENDING 예약 15 일반 취소 409 |
| 환불 | 내 결제 화면에서 예약 12 환불 200. 예약 REFUNDED·좌석 AVAILABLE·결제 CANCELED. 환불 재요청 200, 승인/환불 원장 각 1건 |
| 원장·매출 UI | 승인·환불 원장 표시. 이벤트 4 승인 10,000·환불 10,000·순매출 0 확인. 역전된 조회 기간 400 |
| 단건 대사 | 결제 5 대사 API FOUND 및 화면 “일치”, 결제키·주문번호·금액·수단·상태 일치. PG 대역 결과이며 실제 Toss 아님. 과거 결제 1 NOT_FOUND도 확인 |
| 잘못된 콜백 | orderId 없는 success 화면은 필수 값 부족 안내 |
| 만료 경계 | 예약 14 hold_expired_at을 과거로 주입. 아직 HOLD일 때 ready·confirm 각각 409. 실제 스케줄러가 EXPIRED·좌석 AVAILABLE·결제 6 CANCELED 처리 |
| 승인 대기 보호 | 같은 시각에 만료 시각을 넘긴 예약 15 PAYMENT_PENDING은 HOLD 만료 스케줄러에서 유지 |
| 수동 복구 | 결제 9 retry-finalize → RESERVED, 결제 10 manual-refund → 예약/결제 CANCELED, 결제 11 sync-confirming → APPROVED·RESERVED. 상태 주입 후 실제 API 실행 |
| 수동 복구 검증·멱등 | 빈 환불 사유 400, 비대상 수동 환불 400, 완료된 보상 취소 재요청 200. 사유·action·before/after·outcome 감사 로그 확인 |
| 운영 조회 | 수동 검토 목록·실패 목록 조회 200, 복구 응답 필드 확인. 음수 minAgeSeconds 400. 비대상 gateway-comparison 400 |
| 자동 복구 | 결제 7 CONFIRMING→CONFIRM_FAILED, 결제 12 CANCELING→CANCELED·예약20 REFUNDED, 결제13 APPROVED+PAYMENT_PENDING→RESERVED |
| 실패 이력 종결 | 결제13에 주입한 unresolved RECOVERY_FAILED가 자동 확정 후 resolved=1 |
| 백오프 | 결제14 첫 실패 retry=1·약1분 뒤 nextRecoveryAt. 즉시 재실행 scanned=0. 이후 재시각만 앞당겨 2/4/8분 백오프 관찰 |
| 복구 상한·재개 | 결제14 retry=5에서 CANCEL_FAILED·nextRecoveryAt=NULL·manualReviewRequired=false. 자동 실행 scanned=0. resume-cancel 실행 후 CANCELING·retry=1, 동일 cancellationIdempotencyKey 유지. PG 실패 조건이라 재개 성공 종결은 아님 |
| lease 보호·인계 | 결제14에 30초 token/lease 주입. 유효 시간 중 두 앱 모두 scanned=0·retry=2 유지. 자연 만료 뒤 두 번째 앱 스케줄러가 처리해 retry=3·token 해제. 동시 claim의 문제는 위 별도 결함 참조 |
| Redis-DB 불일치 | 예약23 DB HOLD 상태에서 이번 키만 DEL. 다른 회원으로 같은 좌석 요청 409. 중복 선점 차단 확인. 요청 후 Redis 키 누수 여부는 이번 중단 전 추가 조회 못 함 |
| 모니터링 | 8180 actuator/prometheus 200·실제 결제 메트릭 출력. 8080 두 번째 앱 기동 후 Prometheus target UP·lastError 빈 값 |

## 주요 데이터와 상태 주입 내역

검증 데이터는 삭제하거나 원복하지 않았다. 아래 상태는 마지막 확인 시점이며 스케줄러가 이후 변경할 수 있다.

| 대상 | ID | 마지막 확인 결과/용도 |
|---|---|---|
| 공연장·이벤트·회차 | 3 / 4 / 7 | 이번 정상 검증 상품. 좌석 25602~25621 |
| 비활성 이벤트·회차 | 8 / 11 | 이벤트 active=0, 회차 active=true. 우회 선점 재현 |
| 예약·결제 | 12 / 5 | REFUNDED / CANCELED, 정상 예매·환불 |
| 예약 | 13 | CANCELED, 브라우저 동시 선점 승자·HOLD 취소 |
| 예약·결제 | 14 / 6 | EXPIRED / CANCELED, HOLD 만료 주입 |
| 예약·결제 | 15 / 7 | EXPIRED / CONFIRM_FAILED, 승인 불명확 202·NOT_FOUND 자동 복구 |
| 예약·결제 | 16 / 8 | 비활성 이벤트에서 선점·READY 생성. 이후 만료 가능 |
| 예약·결제 | 17 / 9 | RESERVED / APPROVED, 수동 확정 복구 |
| 예약·결제 | 18 / 10 | CANCELED / CANCELED, 수동 보상 취소 |
| 예약·결제 | 19 / 11 | RESERVED / APPROVED, 수동 조회 복구 |
| 예약·결제 | 20 / 12 | REFUNDED / CANCELED, 자동 취소 복구 |
| 예약·결제 | 21 / 13 | RESERVED / APPROVED, 자동 확정 및 실패 이력 종결 |
| 예약·결제 | 22 / 14 | PAYMENT_PENDING / CANCELING, 실패·claim·상한·수동 재개. 이후 스케줄러 재시도 가능 |
| 예약 | 23 | 회차7·좌석25606 HOLD, Redis 키 제거 후 중복 선점 거절. 이후 만료 가능 |

복구 검증은 이번에 생성·승인한 데이터에 상태/시각/미해결 이력을 SQL로 주입하여 실행했다.
프로세스 크래시·실제 DB 장애·실제 PG 장애가 자연 발생한 것을 재현한 것은 아니다.

## 중단 시 미검증·제약

- 전체 회원 가입 성공·수정·탈퇴·탈퇴 토큰 차단, 관리자 생성 성공·세부 권한 변경·구버전 토큰 차단: 이번 직접 실행에서는 미완료.
- 관리자 일반 역할별 전체 세부 권한 매트릭스, 모든 CRUD 정상/실패 경계, 모든 상태 전이 조합: 일부만 직접 실행.
- 실제 Toss 결제창 인증·승인·환불 및 응답 매핑·멱등성: 미실행.
- 실제 Toss용 `local` 백엔드 8182는 실행 명령을 넣었으나 브라우저 연결 검증은 못 했다.
  별도 Next 3102는 기존 3101 개발 서버와 충돌해 기동 실패. 기존 서버를 중지하지 않았다.
- Grafana health는 200/database ok. 로그인은 compose의 기본 계정으로 실패했고 datasource API도 401.
  비밀번호 초기화·변경은 하지 않았다. 대시보드 그래프·datasource 연결은 미완료.
- DB lock/query/Hikari timeout 실측, 부하 테스트, 실제 PG timeout/5xx, Redis 삭제 실패·트랜잭션 롤백,
  원장 저장 실패 롤백·날짜 경계, PG 호출 횟수 계측: 미실행.
- Redis 고아 키 TTL 복구·누수 대조, 상품 좌석 비활성화 전체 경계: 미완료.
- 자동 스케줄러와 관리자 동시 실행의 전체 경쟁 조합 및 성공 종결의 다중 인스턴스 정합성: 미완료.
  실패 대상의 다중 인스턴스 동시 실행에서는 위 결함이 재현됐다.
- 실제 브라우저 완전 종료·기기 간 체감, 본인 인증, 운영 정책 판단은 사용자 확인이 필요하다.
- API 존재·과거 테스트 존재만으로 미실행 항목을 완료 처리하지 않았다.

## 문서 변경과 이어서 볼 곳

- `docs/feature-checklist.md`의 테스트 근거 수준, 예약 확정 멱등성 근거, APPROVED 복구 대상 범위,
  정상 E2E와 관리자 수동 환불의 구분, REFUND_MANAGE 문서화 설명을 수정했다.
- 이 시점에는 발견 문제 3건의 구현을 수정하지 않았다. 이후 「3건 수정 후 재검증」 절에서 수정했다.
- 기존 `docs/manual-verification.md`에는 작업 시작 전부터 사용자 변경이 있었다. 기존 내용은 덮어쓰지 않았다.
- 브랜치 `docs/full-feature-verification-20260907`의 내용은 아래 3건 수정과 함께 커밋 `53ca420`으로 main에 반영했다.
- 재개 시 이 문서의 발견 문제부터 읽고, 전체 체크리스트의 미실행 항목을 이어서 검증한다.

## 실행 산출물과 프로세스 인계

- `/tmp/event-verification-20260907/api-evidence.json`: 중간 저장한 API 응답 일부(전체 호출 기록은 아님).
- 같은 경로 `approved.png`, `refunded.png`, `pending-202.png`, `confirm-failed-ui.png`, `reconciliation-final.png`.
- 같은 경로 `backend.log`, `backend-second.log`, `backend-toss.log`, `frontend.log`, `frontend-toss.log`.
- 문서 저장 시 앱을 중지하지 않았다. 8180·8080·8182 백엔드와 3101 프론트가 남아 있을 수 있다.
  3102 프론트 기동은 실패했다. 실행 프로세스 종료는 별도 요청 시 진행한다.
- Playwright 제어 Node 세션도 종료하지 않았다. 인증 값은 메모리에서만 사용했고 인증 저장 파일을 만들지 않았다.

## 재개 실행 결과 — 2026-09-07

**확인됨.** 기존 8180 `local,e2e` 앱과 3101 화면, 실제 MariaDB·Redis를 사용했다.
실행 기록 시각은 11:54 및 12:50 KST이며, 두 실행 사이의 간격은 테스트 처리 시간으로 해석하지 않는다.
이번에도 기존 자동 테스트를 대신 실행하지 않고 일회성 Chromium·HTTP·SQL·Redis 검증을 했다.
인증은 고정 계정만 사용했고 회원·관리자 신규 생성, 탈퇴, 권한 변경은 실행하지 않았다.

### 추가로 확인한 정상 경로와 실패 경계

아래 각 행은 **확인됨**이며 `resume-evidence.json`, `resume-more-evidence.json`의 이름과 대상 ID가 실행 근거다.

| 검증 | 실제 결과와 근거 |
|---|---|
| 일반 사용자 관리자 화면 | 독립 사용자 쿠키 컨텍스트에서 `/admin/catalog` 진입 → `/` 이동. `isolated-user-admin-guard` |
| 일반 사용자 관리자 API | members·audit-logs·venues·events 및 복구·원장·매출 경로 요청 7건 모두 403. 뒤 세 경로의 응답은 `/admin/**` 차단 근거이며 개별 핸들러 존재 확인으로 해석하지 않음 |
| 비활성 공연장·이벤트의 신규 상품 차단 | 공연장6 이벤트 생성 409, 이벤트8 회차 생성 409 |
| 예약 이력 보호 | 이벤트4 비활성화 409, 회차7 일시 수정 409 |
| 비활성 회차 접근 차단 | 회차6 상세·좌석 조회·선점 각각 400. 상위 이벤트만 비활성인 경우의 기존 결함과 구분 |
| 다른 회차 좌석 선점 | 회차7·좌석1 요청 409, 요청이 만든 Redis 키 EXISTS=0 |
| DB HOLD·Redis 키 소실 | 예약24·좌석25606 HOLD 및 TTL=300 확인 후 해당 키만 DEL. 같은 사용자 재선점 409, 활성 예약은24 한 건, 키 EXISTS=0. 기존 예약23은 이미 EXPIRED여서 새 예약으로 검증 |
| Redis 고아 키 | AVAILABLE 좌석25607에 12초 TTL 키 주입. 선점409 후 값·TTL 유지, 13초 대기 뒤 EXISTS=0 및 선점200(예약25). 운영 TTL 300초 전체 대기는 아니며 자연 만료 경로 검증 |
| 좌석 상태 화면 | 이벤트4 SVG title에서 해당 좌석의 `선점 중` 반영 확인. 스크린샷은 뷰포트 아래 좌석 일부가 잘리므로 DOM title 기록을 근거로 사용 |
| 공연장 좌석 수정·중복·소유 관계 | 공연장7·좌석5154 좌표 수정200, 기존 좌석5155와 번호 중복400, 다른 공연장 경로로 수정400 |
| 활성 좌석만 회차에 복사 | 좌석5155 비활성화200 후 이벤트9·회차12 생성. 회차 좌석은25674 한 건, venueSeatId=5154·x=15·price=15000으로 API/DB 일치 |
| 이력 없는 상품 수정·비활성화 | 회차12 일시 수정200, 비활성화200 후 공개 좌석 조회·선점400. 이벤트9·공연장7 비활성화 각각200 |
| 실제 DB 행 잠금 timeout | 별도 트랜잭션에서 좌석25602 행 잠금 후 실제 선점 API 호출. 3,038ms에500, 로그 MariaDB1205·`Lock wait timeout exceeded`. 실패 후 DB AVAILABLE·Redis EXISTS=0. 잠금 트랜잭션 ROLLBACK 후 선점200(예약26) |
| 동시 환불·재요청 | 예약26·결제15를 PG 대역으로 승인 후 같은 앱에 환불2건 동시 요청. 200 CANCELED / 202 CANCELING, 이어 재요청200 CANCELED |
| 동시 환불 후 DB·원장 | 예약26 REFUNDED·결제15 CANCELED·좌석25602 AVAILABLE. 원장18 APPROVAL 12,000원, 원장19 REFUND 12,000원 각1건. 취소 멱등키 `b4629ef0-0c50-45d0-a28f-bd53c7c24fe8` 저장 |
| Prometheus 수집 | 8080 target health=up·lastError 빈 값. HTTP 요청2 series, JVM 메모리8, Tomcat 세션1, Hikari active1 조회 성공. 8180 검증 요청을 수집했다고 해석하지 않음 |

코드와 재현의 연결:
- `src/main/java/com/eventticketing/user/service/ReservationService.java:65`, `:80`: 조건부 선점 실패·DB timeout 이후 키 삭제 경로와 실행 결과 일치(**확인됨**).
- `src/main/java/com/eventticketing/admin/service/EventAdminService.java:130`: 활성 공연장 좌석 필터와 실제 복사1건 결과 일치(**확인됨**).
- `src/main/resources/application.yaml:106`: 신규 앱 연결의 행 잠금 timeout=3 설정. 실제 조건부 UPDATE가 약3초에 종료됐지만 세션 변수 직접 조회, JPA 비관적 조회 및 일반 장기 쿼리 timeout까지 검증한 것은 아님.
- `src/main/java/com/eventticketing/global/exception/GlobalExceptionHandler.java:102`: 이번 DB 잠금 예외는 일반 예외 처리로500 반환(**확인됨**). 정합성은 유지됐으나 전용 재시도 안내가 있는 응답은 아님.

### 재개 실행의 정정과 한계

- 첫 스크립트의 `user-admin-screen`은 관리자 API 로그인 때 같은 컨텍스트의 refresh 쿠키가 바뀌어 관리자 화면이 표시됐다.
  **권한 우회 근거에서 제외했다.** 관리자 API 컨텍스트를 분리한 두 번째 실행에서 일반 사용자 화면 차단을 다시 확인했다.
  첫 실행의 명시적 USER Bearer 토큰을 사용한 API403 결과는 이 쿠키 교체와 구분한다.
- 두 번째 스크립트 마지막 DB 대조는 응답의 `paymentId`를 `id`로 잘못 읽어 조회 오류로 종료됐다.
  결제 실행 결과는 이미 저장돼 있으며, 이후 payment.id=15로 읽기 전용 SQL을 실행해 위 원장·최종 상태를 별도로 확인했다.
- 동시 환불은 단일 앱2요청·PG 대역 검증이다. PG 메서드 호출 횟수 계측, 실제 Toss 멱등성, 다중 앱의 성공 종결은 미확인이다.
- Hikari 고갈5초·일반 query5초·원장 저장 실패 롤백·매출 날짜 경계·Redis 삭제 자체의 실패 주입은 이번에도 실행하지 않았다.
  현재 공유 앱의 풀 고갈·DB 장애 주입은 별도 격리 환경에서 검증할 항목으로 남긴다.
- 고정 계정을 보존하므로 회원 탈퇴·관리자 권한 변경과 전체 세부 권한 조합은 미실행이다.
- 실제 Toss 인증·결제·환불, Grafana 인증 이후 대시보드 확인은 이전 제약이 남는다.
- 위 「발견한 문제」3건의 코드는 수정하지 않았고 해결로 표시하지 않았다. 이번 추가 실행에서 별도의 신규 결함을 확정하지 않았다.

### 데이터와 산출물 보존

- 예약24·25는 이후 조회 시 EXPIRED. 예약26·결제15는 REFUNDED/CANCELED로 보존.
- 공연장7·이벤트9·회차12는 비활성화 검증 결과를 그대로 보존. 공연장 좌석5154/5155, 회차 좌석25674도 삭제하지 않음.
- `/tmp/event-verification-20260907/resume-evidence.json`, `resume-more-evidence.json`, `resume-user-admin-guard.png`, `resume-seat-map.png`.
- 같은 경로 `prometheus-targets.json`, `resume-metrics.json`. 임시 경로이므로 영구 보존을 보장하지 않음.
- 인증 토큰·쿠키를 증거 파일에 저장하지 않았다. 이번에 띄운 Chromium은 종료했으며 기존 앱·컨테이너는 유지했다.
- 이 재개 실행에서는 앱 코드를 변경하지 않았다. 기록은 커밋 `53ca420`에 포함했다.


## 3건 수정 후 재검증 — 2026-09-07

앞선 미해결 표기는 수정 전 실행 이력이다. 아래는 코드 수정 후 별도 검증 결과다.

### 수정 내용

- 비활성 상품: 좌석 조회·Redis 선점·결제 준비가 회차와 상위 이벤트의 활성 여부를 함께 검사한다.
  결제 준비는 기존 HOLD에도 적용한다. 승인 후 확정·취소·환불·복구에는 판매 가능 여부 검사를 추가하지 않았다.
- 202 안내: CONFIRMING을 성공으로 표시하지 않는다. 예약 폴링과 기존 결제 상세 조회로 승인 대기·승인 완료·
  실패/만료·취소 상태를 구분한다. 60초 제한 또는 조회 오류에서는 결과 미확정 안내를 표시한다.
- 복구: HTTP OSIV처럼 먼저 읽은 엔티티가 남아 있을 때 다른 작업자의 claim을 덮어쓰는 실패를 H2 회귀 테스트로
  재현했다(수정 전 실패). 기존 비관적 락 안에서 refresh로 최신 DB 값을 읽고, 선점 시 최소 나이·백오프·
  상태·수동 검토·lease 및 APPROVED 예약 상태를 다시 검사한다. 성공·실패 갱신도 최신 token을 검사한다.
  조건부 UPDATE로 전면 교체하지 않고 기존 행 락/도메인 상태 전이 구조를 유지했다.

### 실제 두 인스턴스 검증 — 확인됨

수정 빌드를 8183/8184 두 포트로 실행했다. local,e2e, 실제 MariaDB·Redis, 외부 PG만 대역이다.
기존 8180/8080 앱은 이번 동시 요청의 대상이 아니다. 원시 기록: `/tmp/event-fixes-20260907/results.json`.

| 대상 | 결과 |
|---|---|
| 이벤트8 비활성·회차11 활성 | 좌석 조회400, 선점400 |
| 예약27·결제16 실패 복구 | 두 요청200. 8183 scanned=1/failed=1, 8184 scanned=0. retry 3→4, token NULL, 다음 실행 약8분 뒤 |
| 같은 대상 즉시 재실행 | 양쪽 scanned=0, 백오프 중 재처리 차단 |
| 예약28·결제17 성공 복구 | 두 요청200. 8183 scanned=0, 8184 scanned=1/recovered=1. CANCELED/REFUNDED, retry=0, token NULL |
| 성공 복구 원장 | APPROVAL 1건, REFUND 1건 |

성공 테스트는 PG 대역의 인스턴스별 메모리 차이를 없애기 위해 같은 테스트 결제를 각 앱에서 승인하도록
중간 READY/HOLD 상태를 SQL로 주입했다. 이후 CANCELING을 주입하고 두 앱에 동시에 복구 요청했다.
실패 대상도 테스트 결제에 없는 PG key·CANCELING·retry=3·과거 nextRecoveryAt을 주입했다.
실제 Toss 멱등성·PG 호출 횟수·장시간 lease 초과의 모든 경쟁 조합까지 검증한 것은 아니다.
테스트 데이터는 보존했고, 비활성 상품의 기존 HOLD ready 거절은 자동 서비스 테스트로 확인했다.

### 자동 검증

- 백엔드 전체 335개 테스트 통과(실패/오류/skip 0), 프론트 전체 62개 테스트 통과. typecheck, lint, 프로덕션 빌드 통과.
- 회귀 범위: 비활성 상위 이벤트 조회/선점/ready 차단, 오래된 후보의 선점 거절·백오프 재검사,
  이전 token의 결과 덮어쓰기 차단, 202 불명확/승인/성공/실패/만료/조회 오류/폴링 제한 안내.
- 기존 전체 테스트 중 PaymentReadyConcurrencyTest는 활성 이벤트·회차 fixture 없이 예약만 만들고 있어
  새 판매 가능 조건에 맞게 실제 활성 상품 fixture를 추가했다.

이 3건은 수정·위 범위 재검증 완료다. 기존 문서의 다른 미검증 항목을 완료로 바꾸지는 않는다.

검증용 백엔드8183/8184는 종료하지 않았다. 테스트 데이터와 기존 프로세스도 보존했다. 이 절의 수정과 기록은 커밋 `53ca420`으로 main에 반영했다.

## 후속 결함: claim 상실 시 복구 배치 중단 — 2026-09-07

위 refresh 수정으로 token 소유권 검증이 실제로 동작하게 되면서 드러난 기존 결함이다. 코드 대조와 자동 테스트로 확인했고,
실제 다중 인스턴스 실행으로는 재현하지 않았다.

### 문제

- 복구는 후보 최대 100건을 먼저 모두 claim(lease 30초)한 뒤 순서대로 처리한다. PG 장애로 건당 최대 약 8초
  (connect 3초 + read 5초)가 걸리면 네 번째 건부터 처리 전에 lease가 만료되고, 다른 인스턴스가 새 token으로 claim할 수 있다.
- 원 작업자가 이후 `scheduleRecoveryBackoff`·`registerRecoverySuccess`에서 token 검증에 걸려 `IllegalStateException`을
  받는데, 이 예외가 복구 루프의 catch 블록 안에서 발생하므로 잡히지 않고 밖으로 나갔다.
- 파급: 스케줄러는 남은 배치와 이후 단계(approvals·fulfillment·cancelations)를 그 실행에서 건너뛴다. 관리자 API는 409로
  끝나고 감사 로그가 기록되지 않는다. CONFIRMING 경로는 소유권을 잃은 건에 `RECOVERY_FAILED` 미해결 이력을 남길 수 있었다.
- 수정 전에는 OSIV 캐시 때문에 검증이 항상 통과해 예외 대신 덮어쓰기(원래 결함)가 일어났고, 스케줄러 경로에서는
  lease 상실이 실제로 발생해야 해서 재현되지 않았다.

### 조치

- `PaymentRecoveryClaimLostException`(IllegalStateException 하위)을 추가하고 `Payment.validateRecoveryClaim`이 이를 던진다.
  기존 409 매핑과 기존 테스트의 예외 타입 단언은 유지된다.
- `PaymentRecoveryService`의 네 복구 루프를 공통 `processClaims`로 묶었다. 건별 처리에서 claim 상실 예외는 다른
  RuntimeException보다 먼저 잡아 그대로 올리고, `processClaims`가 warn 로그 후 해당 건만 건너뛴다. 실패 이력·백오프·
  메트릭은 기록하지 않는다. 새 소유자가 자기 결과를 기록한다.
- `PaymentRecoveryResult`에 `claimLost` 건수를 추가했다. 기존 3인자 생성자는 유지되고 관리자 감사 로그 문자열에도 포함된다.

### 검증

- 단위(PaymentRecoveryServiceTest) 3건: 백오프 기록 시점 상실 → 실패 0·claimLost 1·다음 건 정상 처리, 성공 기록 시점 상실 →
  실패·이력·메트릭 미기록, CONFIRMING 상실 → RECOVERY_FAILED 이력 미기록.
- 통합(PaymentRecoveryClaimLossIntegrationTest, H2·실제 트랜잭션·PG만 대역) 1건: PG 취소 호출 중 SQL로 lease를 만료시키고
  다른 token으로 claim한 뒤 배치가 예외 없이 끝남. 결과 scanned 2·failed 1·claimLost 1. 잃은 건은 새 token 유지·retry 0,
  정상 실패 건은 retry 1·백오프 예약·token 해제.
- 백엔드 전체 339개 테스트 통과(실패/오류/skip 0). 프론트는 변경 없음.
- 통합 테스트 데이터는 나이 10초로 두어 각 테스트 컨텍스트에 떠 있는 실제 스케줄러(minAge 1분)에 잡히지 않게 했다.
  처음 시도에서는 스케줄러가 먼저 처리해 scanned=0이 나왔고, 그 로그에서 새 건너뛰기 경로가 스케줄러 스레드에서 동작함을 확인했다.

### 건별 claim 전환

- 후보 최대 100건을 먼저 모두 claim하던 구조를 각 건 처리 직전에 claim하는 구조로 바꿨다(`recoverCandidates`).
  lease 30초가 감당할 시간이 배치 전체에서 한 건의 처리 시간(PG 호출 1회와 DB 전이 몇 개)으로 줄어,
  위 claim 상실이 실제로 일어날 조건이 거의 사라진다. 상실 시 건너뛰는 처리는 그대로 유지한다.
- `scanned` 의미는 유지한다. claim에 성공해 처리를 시작한 건수이며, claim에 실패한 후보는 세지 않는다.
- 검증: 단위 테스트 1건 추가(두 번째 건의 claim이 첫 건의 PG 호출 뒤에 일어나는 순서를 InOrder로 확인).
  기존 claim 상실 단위·통합 테스트는 새 구조에서도 통과. 백엔드 전체 340개 테스트 통과(실패/오류/skip 0).
- 실제 다중 인스턴스 실행으로 재검증하지는 않았다. 두 앱 동시 실행의 단일 처리 결과는 위 「실제 두 인스턴스 검증」이
  근거이며, 이번 변경은 claim 시점만 옮기고 claim 자체의 락·검사 로직은 바꾸지 않았다.

### OSIV 비활성화

- 공용 `application.yaml`의 `spring.jpa.open-in-view: false`로 모든 프로필(local·e2e·test)을 운영과 동일하게 맞췄다.
  `application-prod.yaml`의 명시 설정은 그대로 둔다.
- 엔티티에 지연 로딩 연관(`@OneToMany` 등)이 없고 Member의 `@ElementCollection`은 EAGER라 응답 변환 단계에서
  세션이 필요하지 않다. 백엔드 전체 340개 테스트 통과, 테스트 로그에 OSIV 기본 활성 경고와
  LazyInitializationException 없음.
- 실제 기동 확인 결과는 아래 「OSIV 비활성 기동 확인」을 따른다.
- 의미: 이제 관리자 복구 API 경로도 REQUIRES_NEW마다 새 EntityManager를 쓴다. refresh 방어는 설정과 무관한
  보험으로 유지한다.

#### OSIV 비활성 기동 확인 — 확인됨

현재 소스를 `bootJar -x test`로 빌드해 `local,e2e`·8185 포트로 기동한 뒤 비로그인 공개 조회를 호출하고 종료했다.
기존 8180/8080/8183/8184 앱은 이 변경 이전 빌드이며 건드리지 않았다.

| 요청 | 결과 |
|---|---|
| `GET /events`, `GET /events/4`, `GET /events/4/schedules`, `GET /event-schedules/7/seats` | 모두 200 |
| `GET /event-schedules/11/seats` (상위 이벤트 8 비활성) | 400, 수정 1 유지 |
| 기동 로그 | Started 4.0초. OSIV 기본 활성 경고 0건, LazyInitializationException·ERROR 0건 |

로그인이 필요한 화면·API와 관리자 복구 API는 이 기동에서 호출하지 않았다. `/actuator/prometheus`는 8185에서 404였고
관리 포트 분리 여부는 확인하지 않았다. OSIV와 무관한 항목이라 판단만 보류한다.

### 남은 항목

- claim 상실 건수의 메트릭 노출은 하지 않았다. 현재는 warn 로그와 응답·감사 로그의 `claimLost`로만 확인한다.
- 이 절의 코드와 기록은 커밋 `34c5c06`으로 main에 반영했다. 2026-09-09에 origin 푸시까지 완료했다.
