# Event Ticketing TODO

이 문서는 기능 구현 상태와 앞으로 구현할 기능만 정리한다.
코드 분석, 로컬 실행 검증, Docker/모니터링 확인, Toss 실연동처럼 사람이 직접 실행해야 하는 항목은 `docs/manual-verification.md`에서 관리한다.

## 구현됨

### 회원/인증

- 회원 가입
- 로그인
- 토큰 재발급
- 로그아웃
- 회원 정보 수정
- 회원 탈퇴

### 이벤트/공연장/좌석

- 공연장 생성
- 공연장 좌석 단건 생성
- 공연장 좌석 벌크 생성
- 이벤트 생성
- 이벤트 목록 조회
- 이벤트 상세 조회
- 이벤트 회차 생성
- 이벤트 회차 목록 조회
- 이벤트 회차 상세 조회
- 회차 생성 시 공연장 좌석 기반 회차 좌석 자동 생성
- 회차 좌석 목록 조회

### 예약/좌석 선점

- Redis 기반 좌석 선점
- 조건부 업데이트 기반 좌석 선점 비교 API
- 비관적 락 기반 좌석 선점 비교 API
- 내 예약 목록 조회
- 예약 상세 조회
- 결제 전 `HOLD` 예약 취소 (`PAYMENT_PENDING`은 결제 결과 확인 전 일반 취소 차단)
- 만료된 선점 예약 처리 스케줄러

### 결제/환불

- Toss 결제 준비 API
- Toss 결제 승인 confirm 서버 검증
- 동일 결제 승인 재요청 멱등 처리 (`APPROVED` 로컬 확정 재개, `CONFIRMING` PG 조회 후 200/202)
- 결제 승인 후 예약/좌석 확정
- 결제 승인 시작 시 예약 `PAYMENT_PENDING` 전환
- `CONFIRMING` 장기 체류 결제 Toss 조회 기반 자동 복구 스케줄러
- Toss PG connect/read timeout 설정과 결과 불명확 상태·실패 이력 처리
- 예약 확정 실패 시 보상 취소 시도
- confirm 실패 시 예약 `PAYMENT_PENDING`을 `HOLD`로 복원
- `APPROVED` 장기 체류 결제 자동 복구 스케줄러
- `APPROVED + PAYMENT_PENDING`만 예약 확정 복구 대상으로 선별해 정상 완료 결제 제외
- 결제 후 환불 API
- 환불 재요청 멱등 처리 (`CANCELING` 202, 완료된 `CANCELED` 200, `CANCEL_FAILED` 수동 검토)
- 사용자 환불과 보상 취소 목적 구분 (`PaymentCancellationType`)
- `CANCELING` 결제 자동 복구 스케줄러
- `CANCELING` 결제 수동 복구 API
- 내 결제 목록 조회
- 결제 상세 조회
- 결제 실패 이력 저장
- 결제 수단/카드 정보 스냅샷 저장 및 조회 응답 제공
- 복구 재시도 백오프·상한과 사람 개입(`manualReviewRequired`) 처리
- 복구 성공 시 미해결 실패 이력 `resolved` 일괄 종결

### 문서/관측

- k6 좌석 선점 부하 테스트 스크립트
- Prometheus + Grafana 로컬 모니터링 설정
- 프론트엔드 연동용 REST Docs 생성

## 구현 필요

### 1. `CANCEL_FAILED` 재처리 정책과 구현

상태:

```text
부분 구현 (고정 멱등키·수동 재개 구현, 자동 재구동은 보류)
```

현재 결정:

```text
재시도 카운트/백오프/상한은 Payment(recoveryRetryCount, nextRecoveryAt, manualReviewRequired)에 둔다.
payment_failure는 append-only 감사 이력으로 유지하고 재시도 기준 데이터로 쓰지 않는다.
CANCEL_FAILED는 PG 취소 호출 자체가 반복 실패한 상태라 자동 재구동하지 않는다.
운영자가 PG 상태를 확인한 뒤 저장된 동일 멱등키로 수동 재개한다.
```

구현됨:

- 재시도 횟수 상한 (기본 5회)
- 지수 백오프 (1분 시작, 상한 15분)
- 상한 초과 시 자동 대상 이탈 (CANCELING→CANCEL_FAILED, CONFIRMING/APPROVED→manualReviewRequired)
- 재시도 카운트는 `Payment.recoveryRetryCount` (감사 이력과 분리)
- 결제별 고정 `cancellationIdempotencyKey` 저장 및 Toss 취소 요청 전달
- `CANCEL_FAILED -> CANCELING` 수동 재개 API와 관리자 감사 이력
- `FULFILLMENT_FAILED -> CANCELING` 기존 고아 데이터 자동 복구
- 예약 확정 실패 기록과 보상 취소 시작을 한 로컬 트랜잭션으로 원자화
- 취소 응답의 `paymentKey`·`orderId`·`totalAmount`·최종 `CANCELED` 상태 대조
- 취소 timeout 후 PG 조회 (`CANCELED` 종결, `DONE` 동일 멱등키 재취소, 나머지 불명확 유지)
- 일반 환불·보상 취소·복구 취소의 응답 검증 경로 통일
- 복구 대상의 30초 lease + UUID token claim 및 성공/백오프 token 소유권 검증
- 동시 claim 시 한 작업자만 성공하는 H2 DB 통합 테스트
- MariaDB 11.4에서 동일 동시 claim 테스트 통과

구현 필요:

- Toss 취소 멱등성 검증 (자동 스케줄러·수동 복구·다중 인스턴스의 중복 실행 포함)
- 이미 취소된 결제 응답 처리 (Toss 실연동 영역)
- 실제 MariaDB에서 스케줄러와 수동 복구 동시 실행 검증
- `CANCEL_FAILED` 자체를 다시 자동 취소하는 재구동 스케줄러
- CONFIRMING/APPROVED의 `manualReviewRequired` 해제(재개) 운영 API

### 2. 복구 실패 관측성 보강

상태:

```text
부분 구현
```

현재 구현:

- `CANCELING` 복구 실패는 로그와 배치 결과 카운트로 확인 가능
- 일반 결제 실패는 `payment_failure`에 저장
- 복구 실패도 `payment_failure`에 저장
- 장기 체류 `CANCELING`/`APPROVED` 결제 조회 API
- 운영자가 볼 수 있는 실패 이력 조회 API
- 재시도 카운트/백오프/사람 개입(`manualReviewRequired`)으로 수동 처리 대상 구분
- 복구 대상 조회 응답에 `recoveryRetryCount`/`manualReviewRequired`/`nextRecoveryAt` 노출
- 복구 성공 시 미해결 실패 이력 `resolved` 처리

구현 필요:

- 반복 실패 알림 규칙 정의 (Prometheus alert 또는 Slack 연동)
  - 지표는 준비됐다. `payment_manual_review_total`(자동 처리 이탈)과
    `payment_compensation_total`(승인된 결제 되돌림)이 알림을 걸 지점이다.
- `manualReviewRequired` 장기 체류 대상 전용 조회/알림

### 3. 관리자/사용자 권한 분리

상태:

```text
구현 완료
```

현재 구현:

- 회원 역할 모델 및 `USER`/`ADMIN`/`SUPER_ADMIN` 역할 정의
- DB에서 직접 초기화하는 `SUPER_ADMIN` 역할 정의
- 신규 회원의 기본 역할을 `USER`로 저장
- 관리자 세부 권한과 `member_permission` 저장 모델
- JWT에 역할·세부 권한·`tokenVersion` claim을 포함하고 인증 권한으로 복원
- 권한 변경 시 `tokenVersion` 증가 및 기존 access token 인증 차단
- `/admin/**` API를 `ADMIN` 역할로 제한
- 결제 복구 실행·대상·실패 이력 API를 `/admin/**`으로 이동
- 결제 복구 조회·실행 권한 분리
- 관리자 계정 생성·목록·권한 변경 API
- 관리자 생성·권한 변경·결제 복구 실행 감사 로그
- 공연장·이벤트·회차·좌석 생성 API의 세부 권한 제한
- 복구 API의 `minAgeSeconds`를 0 이상으로 검증

관리자 결제 운영 기능을 시작하기 전에 우선 구현한다. 관리자 페이지의 수동 환불과 복구 작업은
모두 `/admin/**` 아래의 ADMIN 전용 유스케이스로 제공하고, 상태를 직접 덮어쓰는 API는 만들지 않는다.

### 4. 관리자 좌석 가격 관리

상태:

```text
미구현
```

현재 구현:

- 회차 생성 시 `defaultPrice`로 모든 회차 좌석의 판매가를 동일하게 저장
- 결제 준비 금액은 회차 좌석의 `price`를 서버 기준으로 사용

구현 필요:

- 회차 생성/수정 화면에서 좌석 타입 또는 구역별 가격 입력
- 회차 좌석 가격 일괄 수정 API
- 특정 좌석 개별 가격 수정 API
- 판매 오픈 이후 가격 변경 가능 여부 정책
- 예약/결제 금액 스냅샷과 가격 변경 이력 분리

### 5. 테스트용 예약 API 분리

상태:

```text
구현 완료
```

대상:

- `POST /reservations/conditional/hold`
- `POST /reservations/pessimistic/hold`

구현 내용:

- 운영 기본 API는 Redis 기반 선점만 유지
- 비교용 API는 `local`/`test` profile 전용 컨트롤러로 분리

### 6. 운영 DB 전환과 마이그레이션

상태:

```text
부분 구현
```

구현됨:

- local profile은 도커 MariaDB 사용 (`docker-compose.db.yml`)
- local profile은 `ddl-auto: update`로 재시작 후에도 데이터 유지
- test profile은 H2 in-memory 유지 (도커 없이 테스트 실행)
- 수동 테스트용 시드 스크립트 (`scripts/seed-local.py`)

남은 과제:

- prod profile은 운영 DB + `ddl-auto: validate`
- Flyway 또는 Liquibase 도입

### 8. 승인된 결제가 hold 만료 재검사로 강제 취소되는 버그 (fix)

상태:

```text
수정 완료 (티어 H)
```

증상:

```text
사용자가 hold 만료(5분) 직전에 결제하면, Toss confirm 왕복이 경계를 넘길 때
이미 PG 승인(과금)된 결제가 예약 확정 단계에서 만료로 판정돼 강제 보상 취소/환불되고 좌석도 풀린다.
```

원인:

```text
Reservation.confirmPaid()가 holdExpiredAt 만료를 다시 검사한다.
결제 진입 시 예약은 PAYMENT_PENDING이고 이 상태는 만료 대상이 아니어야 한다(설계 의도).
즉 PAYMENT_PENDING 진입 이후의 만료 재검사는 설계와 모순이다.
```

수정 내용:

```text
PAYMENT_PENDING(결제/확정 진행 중)에서는 confirmPaid의 hold 만료 재검사를 하지 않는다.
캡처된 결제는 만료로 되돌리지 않고 RESERVED로 확정한다.
```

### 9. PG 승인 후 예약 확정 transient 실패 자동 복구 (B안)

상태:

```text
설계 확정, 구현 대기 (티어 H, 8번 만료 경계 수정과 분리)
```

목표:

```text
정상 처리 → 즉시 재시도 → 자동 복구 → 자동으로 판단할 수 없을 때만 관리자 개입
```

현재 동작:

```text
PG 승인 후 finalizeApprovedPayment가 transient DB 오류로 재시도 한도를 소진하면
Payment를 FULFILLMENT_FAILED로 바꾸고 즉시 보상 취소한다.
반면 APPROVED 복구 스케줄러에서 같은 transient 오류가 발생하면 APPROVED를 유지하고 백오프 재시도한다.
```

결정 방향:

```text
transient/결과 불명확 오류
  → Payment APPROVED + Reservation PAYMENT_PENDING 유지
  → recoverStuckApprovals 자동 재시도

예약 확정 불가능이 명확한 비즈니스 오류
  → FULFILLMENT_FAILED
  → 자동 보상 취소

복구 상한 초과 또는 안전한 자동 판단 불가
  → manualReviewRequired
  → 자동 처리 중단 후 관리자 최종 확인
```

결정 완료:

```text
오류 분류
  → PaymentFailureClassifier 로 한 곳에 모은다.
    분류가 즉시 경로와 복구 경로에 흩어져 있는 것이 이 문제의 원인이다.

confirm 응답
  → 확정까지 끝난 경우 200, transient 로 확정이 미뤄진 경우 202.
    ApiResponse 를 그대로 반환하면 HTTP 코드가 200 으로 고정되므로
    confirm 만 ResponseEntity 로 감싼다. 응답 본문 형식은 유지한다.

프론트 추적
  → 기존 GET /reservations/{reservationId} 를 폴링해 RESERVED 전환을 확인한다.
    서버 신규 API 는 만들지 않는다.

복구 상한 초과
  → 자동 환불하지 않고 manualReviewRequired 로 사람 개입에 넘긴다.
    Payment.recordRecoveryFailure 에 이미 구현되어 있어 추가 작업이 없다.
```

전제 (확인됨):

```text
finalizeApprovedPayment 는 예약이 이미 RESERVED 면 그대로 반환하므로 멱등이다.
즉시 경로의 성공 여부가 불확실해도 복구 스케줄러가 다시 돌려 안전하다.
```

구현 단계:

```text
1단계  완료  PaymentService.confirm 의 transient 실패를 보상 취소 경로에서 분리
             recoverConfirmingAfterGatewayException 에도 같은 결함이 있어 함께 수정했다
2단계  완료  confirm 200/202 분리 (PaymentConfirmOutcome, ResponseEntity)
             프론트는 202 수신 시 GET /reservations/{id} 폴링으로 RESERVED 를 확인한다
3단계  완료  PaymentFailureClassifier 로 즉시/복구 경로의 예외 분류 통일
             흩어져 있던 catch 절 5곳이 같은 판단을 호출한다
4단계  완료  승인 건수, 확정 재시도, 복구 성공/실패, 보상 취소 메트릭 (2번 항목과 함께)
             PaymentMetrics 에 이름을 모으고 기동 시 0으로 미리 등록한다
```

테스트로 확인할 것:

- transient 재시도 소진 시 `FULFILLMENT_FAILED` 로 가지 않고 `APPROVED` 유지
- 이후 `recoverStuckApprovals` 가 `RESERVED` 로 마무리
- 영구 비즈니스 오류는 기존대로 보상 취소
- 복구 상한 초과 시 `manualReviewRequired` 전환

관련 항목:

- 12번 (예약 확정 시 Redis 선점 키 삭제 시점). 원인은 다르지만 1단계를 넣으면
  해당 경로를 더 자주 타므로 함께 처리한다.

### 10. 관리자 결제 운영과 최종 수동 환불

상태:

```text
미구현 (권한 분리 후 진행)
```

운영 원칙:

```text
시스템이 안전하게 처리할 수 있으면 자동 처리한다.
관리자 수동 환불은 자동 복구와 자동 보상 취소로도 종결할 수 없는 예외의 최종 안전장치다.
관리자가 Payment/Reservation 상태를 임의 값으로 직접 변경하게 하지 않는다.
```

구현 필요:

- ADMIN 전용 결제 목록·상세·실패 이력 조회
- `manualReviewRequired` 대상 전용 필터와 장기 체류 알림
- 로컬 Payment/Reservation/ScheduleSeat 상태와 Toss 실제 상태 비교 조회
- 허용된 유스케이스만 제공: PG 상태 동기화, 예약 확정 재시도, 최종 수동 환불
- 자동 복구 진행 중에는 원칙적으로 수동 환불 비활성화
- 수동 환불 요청 사유 필수화
- 관리자 작업 감사 로그 (처리자, 처리 전 상태, 작업 종류, 사유, 성공/실패, 시각)
- 관리자 작업의 중복 실행과 멱등성 테스트

수동 환불 대상 예시:

```text
복구 재시도 상한을 초과한 APPROVED + PAYMENT_PENDING
PG 상태와 로컬 상태가 불일치해 자동 판단할 수 없는 결제
자동 취소가 반복 실패한 CANCEL_FAILED
고객 문의·공연 취소 등 운영상 강제 환불이 필요한 정상 RESERVED 예약
```

### 11. 결제 원장 기반 매출 집계와 PG 대사

상태:

```text
미구현 (정산 범위 확정)
```

이번 프로젝트의 정산 범위:

```text
포함: 승인·환불 원장, 기간/이벤트/회차별 매출 집계, 단건 PG 대사
보류: 판매자 지급, 실제 송금, 세금, 수수료 배분, 정산 확정 후 차감, 기간 전체 PG 배치 대사
```

설계 원칙:

```text
Payment는 현재 처리 상태를 표현한다.
정산은 과거의 금액 이동을 재현해야 하므로 Payment.status만 집계하지 않는다.
승인과 환불을 append-only 결제 원장 항목으로 각각 기록한다.
```

원장 후보:

```text
PaymentLedgerEntry
  id
  paymentId
  type (APPROVAL / REFUND)
  amount
  provider
  providerTransactionKey
  occurredAt
  createdAt
```

금액 기록 예시:

```text
APPROVAL  +150,000
REFUND    -150,000
순매출           0
```

구현 필요:

- 결제 승인과 환불 완료 시 원장 중복 기록 방지 및 멱등성 보장
- 기간별 승인 총액, 환불 총액, 순매출, 승인/환불 건수 집계
- 이벤트별·회차별·결제 수단별 매출 집계
- 관리자 매출 요약·상세 조회 API
- 로컬 결제와 Toss 결제의 단건 상태·orderId·금액 비교
- 대사 결과 `MATCHED`/`STATUS_MISMATCH`/`AMOUNT_MISMATCH` 등 표현
- 원장과 Payment 상태 불일치 테스트

### 12. 예약 확정 시 Redis 선점 키 삭제 시점

상태:

```text
미구현 (티어 H, 9번에서 분리)
```

문제:

```text
completePaidReservation 이 DB 트랜잭션 안에서 Redis 선점 키를 삭제한다.
Redis 는 DB 트랜잭션에 참여하지 않으므로 삭제가 먼저 반영되고 커밋이 실패하면
선점 흔적만 사라지고 예약은 PAYMENT_PENDING 으로 남는다.
Redis 선점이 1차 관문이므로 다른 사용자가 같은 좌석을 다시 선점할 수 있다.
```

방향:

```text
삭제를 TransactionSynchronization.afterCommit 으로 옮긴다.
실패 모드가 뒤집힌다.

현재  Redis 삭제 성공 + DB 롤백 → 선점 흔적 없이 예약 미확정 (이중 선점 가능)
변경  DB 커밋 성공 + Redis 삭제 실패 → 키만 남음 (TTL 로 자연 정리, 이중 선점 없음)
```

구현 필요:

- `completePaidReservation` 의 Redis 삭제를 커밋 이후로 이동
- 커밋 이후 삭제가 실패해도 확정이 롤백되지 않는지 확인
- 선점 키에 TTL 이 항상 설정되는지 확인 (잔여 키의 자연 정리 근거)
- 커밋 실패 시 선점 키가 유지되어 이중 선점이 생기지 않는 테스트

참고:

```text
9번 1단계를 넣으면 transient 재시도로 이 경로를 더 자주 타므로 함께 처리한다.
원인이 다르므로 커밋은 분리한다.
```

### 13. 권한 개발 전 회원 인증 정합성 보강

상태:

```text
부분 구현 (티어 H 포함)
```

문제:

```text
회원 탈퇴는 Member.status만 DELETED로 바꾸고 현재 refresh/access token 자체를 폐기하지 않는다.
현재 JWT 필터의 회원 상태·tokenVersion 대조로 기존 access token 사용은 차단되지만 Redis 토큰 정리는 남아 있다.
회원가입의 loginId 중복 검사는 조회 후 저장 방식이며 DB unique 제약이 없어 동시 가입을 막지 못한다.
```

구현 필요:

- 회원 탈퇴 시 Redis refresh token 삭제
- 탈퇴 요청에 사용한 access token 블랙리스트 등록
- 비밀번호 변경 시 기존 세션을 유지할지 전부 폐기할지 정책 결정
- `member.login_id`에 `nullable = false`와 DB unique constraint 추가
- 동시 회원가입 unique 위반을 일관된 409 응답으로 변환
- 탈퇴 직후 기존 access token으로 보호 API 접근이 거부되는 통합 테스트
- 동일 loginId 동시 가입 시 한 건만 성공하는 동시성 테스트

구현됨:

- 인증 요청마다 회원 활성 상태와 JWT `tokenVersion`을 DB 값과 비교
- 탈퇴 회원의 기존 access token 즉시 거부
- 관리자 권한 변경 전 access token 즉시 거부

### 권장 구현 순서

```text
1. Toss 취소 멱등키·응답 검증·복구 작업 claim
2. 회원 탈퇴 토큰 폐기와 loginId DB unique 제약
3. 예약 확정 Redis 선점 키 삭제를 커밋 이후로 이동
4. 자동 복구 상한 초과 대상의 관리자 최종 수동 환불
5. PaymentLedgerEntry 승인·환불 원장
6. 기간·이벤트·회차별 매출 집계
7. 단건 PG 대사
```
