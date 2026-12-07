# Payment Flow

결제 도메인은 Toss Payments 테스트 API를 기준으로 결제 준비, 승인, 예약 확정, 실패 보상 처리를 담당합니다.

## 다중 좌석 예약 (2026-09-22)

- `POST /reservations/hold`는 `{ "scheduleId": 1, "scheduleSeatIds": [10, 11] }`로 같은 회차의 1~10석을 받는다. 빈 목록·중복·잘못된 ID·10석 초과를 거절한다. 기존 `scheduleSeatId` 단건 요청도 지원하지만 두 필드를 동시에 보내면 거절한다.
- 선택한 좌석을 ID 순서로 선점하고 하나의 예약에 묶는다. Redis 일부 선점 실패 또는 DB 조건부 UPDATE 실패 시 전체 요청을 실패시킨다. DB 변경은 한 트랜잭션으로 롤백하고 시도한 Redis 키는 소유권 토큰을 비교해 정리한다.
- `reservation_seat`는 예약의 전체 좌석 목록이다. 기존 `reservation.schedule_seat_id`와 응답의 `scheduleSeatId`는 호환용 대표 좌석이다. 연결 행이 없는 기존 예약은 대표 좌석 하나로 읽는다. 신규 클라이언트는 `scheduleSeatIds`를 사용한다.
- 결제 준비 금액은 서버에서 예약에 속한 모든 좌석 가격을 합산한다. 같은 예약의 READY 재요청은 합계 금액을 검증한 뒤 재사용한다. 선택 좌석은 홀드 후 변경하지 않는다.
- 승인 후 확정·HOLD 취소·만료·환불·실패 보상은 예약에 속한 모든 좌석에 적용한다. 부분 취소/부분 환불은 지원하지 않는다.
- 내 예약/내 결제 목록의 `seatLabels`는 전체 좌석 표시 목록이다. Redis 없는 비교용 벤치마크 API는 기존 단일 `scheduleSeatId` 계약을 유지하며 다중 요청을 거절한다.
- 운영 DB에는 `docs/sql/2026-09-22-multi-seat-reservation.sql`을 먼저 적용한다. 구버전 앱은 대표 좌석만 처리하므로 다중 예약 생성 후 구버전 혼용/롤백은 지원하지 않는다. local은 `ddl-auto=update`로 테이블을 생성한다.

## 판매 마감과 승인 (2026-10-02)

- 좌석 조회·선점·결제 준비는 회차 시작 시각 이후 `EVENT_SCHEDULE_CLOSED`(409)로 거절한다. 활성 여부와 시작 시각은 `findBookableStartsAtById` 한 번으로 판정한다. Redis 선점 경로는 이 조회를 SETNX 뒤 승자의 트랜잭션 안에서 좌석 변경 전에 실행하므로(2026-12-07), SETNX에서 탈락한 요청은 DB에 가지 않는다. 그 결과 마감·비활성 회차에서 이미 선점 키가 있는 좌석을 요청하면 `SCHEDULE_SEAT_NOT_AVAILABLE`(409)이 먼저 나가고, 키를 잡은 요청만 회차 오류를 받은 뒤 자기 토큰의 키를 정리한다.
- **승인(confirm)에는 마감 검사를 두지 않는다.** 시작 전에 결제 준비를 마치고 PG 창에 들어간 사용자가 시작 직후 돌아오는 경우를 실패시키지 않기 위해서다. 이 경우 결제는 승인·확정되고, 환불은 시작 이후라 `REFUND_NOT_ALLOWED_AFTER_START`로 막힌다. 시작 직전 결제는 "입장 가능하지만 환불 불가"라는 뜻이며 의도한 정책이다.
- 결제 준비가 마감으로 거절된 선점은 연장 전이라 원래 만료 시각에 스케줄러가 푼다. 시작 이후에는 아무도 살 수 없는 좌석이므로 남겨 두어도 손해가 없다.

## 선점 연장 (2026-10-02)

- 선점은 생성 시 5분(`Reservation.HOLD_MINUTES`)이다. 결제 준비(`POST /payments/toss/ready`)에 **처음** 들어갈 때 **현재 만료 시각에 5분을 더한다**. 결제창을 여는 동안 만료돼 승인이 거절되는 일을 줄이려는 것이다.
- "지금 + 5분"으로 다시 채우는 방식은 선점 직후에 누르면 몇 초밖에 돌려받지 못해 의미가 없어서 쓰지 않는다. 더하는 방식이면 원래 5분 + 5분 = 생성 기준 10분이 되어 상한(`MAX_HOLD_MINUTES`)과 정확히 맞는다.
- 이미 연장된 선점(만료 시각이 생성 + 5분보다 뒤)은 결제 준비를 다시 눌러도 늘리지 않는다. 추가 컬럼 없이 이 비교로 판정한다.
- createdAt이 없는 예약(SQL로 넣은 행)은 연장 여부를 판정할 수 없어 연장하지 않는다. 연장은 결제 준비의 모든 거절 검사(진행 중 결제, READY 불일치, 좌석 없음)를 통과한 뒤에 하므로 롤백될 요청이 Redis TTL만 늘려 두는 창이 좁다. 그래도 롤백되면 TTL만 길어지는데, 만료 스케줄러가 토큰 확인 후 키를 지워 1주기 안에 닫힌다.
- 예약 취소는 만료 스케줄러와 같은 "예약 행 → READY 결제" 순서를 유지한다. confirm(결제 행 → 예약 행)과 같은 예약에서 ms 단위로 겹치면 InnoDB가 교착을 즉시 감지해 한쪽을 되돌리고, 그 경우 409 `CONCURRENT_UPDATE`("잠시 후 다시 시도")로 안내한다. READY 결제를 `FOR UPDATE`로 먼저 잡아 순서를 맞추는 방안은 2차 리뷰에서 기각했다. `reservation_id` 인덱스가 없으면 그 조회가 READY 결제 전체에 범위 락을 걸어 다른 사용자의 결제 준비·승인까지 대기시키고, 같은 예약의 ready·스케줄러와 새 교착을 만들기 때문이다.
- `payment(reservation_id, status)` 인덱스를 추가했다(`docs/sql/2026-10-02-payment-reservation-status-index.sql`). 결제 준비·취소·스케줄러의 예약별 결제 조회가 풀스캔을 타지 않게 한다.
- DB 만료 시각이 늘어난 만큼 Redis 선점 키 TTL도 소유권 토큰을 확인한 뒤 늘린다(`ReservationHoldKeyManager.extendIfOwned`, GET+PEXPIRE Lua). 키가 이미 TTL로 사라졌으면 되살리지 않는다. 좌석 상태의 원본은 DB라 키가 없어도 조건부 UPDATE가 남의 선점을 막는다.
- 응답 `holdExpiredAt`으로 새 만료 시각을 내려 화면 타이머가 갱신된다. 승인 시작(`PAYMENT_PENDING`) 이후에는 만료 스케줄러가 건드리지 않으므로 타이머의 의미가 사라진다.

## 오류 코드 (2026-09-22)

결제·예약 오류 응답의 `code`는 `ErrorCode` 이름이다. 프론트는 `code`로 사용자 문구를 고르고 `message`는 진단용이다. 코드 목록과 설계 메모는 `docs/error-codes.md`.

## Architecture (먼저 읽기)

결제가 복잡해 보이는 이유는 세 가지다. 이 셋만 이해하면 나머지는 흐름을 따라가면 된다.

### 1. 서비스가 둘로 나뉜 이유 — 사가(saga) 패턴

외부 PG 호출(Toss)은 되돌릴 수 없고 느리다. 그래서 PG 호출을 하나의 DB 트랜잭션 안에 넣지 않는다. 대신 역할을 둘로 나눈다.

```text
PaymentService              (@Transactional 아님 — 오케스트레이터)
  - 단계 순서 조율: 상태 전이 → PG 호출 → 상태 전이 → 예약 확정
  - 실패 시 보상(취소) 트리거
  - 일시적 DB 오류 재시도 루프

PaymentTransactionService   (모든 메서드 REQUIRES_NEW — "한 단계 = 한 커밋")
  - startConfirm / markApproved / markCanceling / recordFailure ...
  - 각 상태 전이를 독립 트랜잭션으로 즉시 커밋
```

핵심: 오케스트레이터가 PG 호출 도중 죽어도 직전까지의 상태 전이는 이미 커밋돼 있다. 그래서 **중간에 멈춘 결제를 복구 스케줄러가 이어받을 수 있다.** 이게 결제 도메인 설계의 뼈대다.

### 2. `APPROVED`는 두 의미를 겸한다

`APPROVED`는 "방금 PG 승인됨(예약 확정 대기)"과 "다 끝남(예약 RESERVED 확정됨)"을 같은 상태로 표현한다. 결제 자체에는 별도의 "완료" 상태가 없고, 완료 여부는 예약 상태(`RESERVED`)로 판단한다. `finalizeApprovedPayment`가 멱등한 이유이기도 하다(APPROVED 건을 다시 확정 시도해도 안전).

### 3. 복구 경로가 두 군데 있다

- `PaymentService` 안의 **인라인 복구**: `confirm()` 중 PG 예외가 나면 그 자리에서 PG 조회로 실제 승인 여부를 확인.
- `PaymentRecoveryService`의 **스케줄러 복구**: 나중에(60초 주기) 장기 체류 상태를 훑어 마무리.

둘은 목적이 같고 로직이 유사하다. (중복 정리는 후속 리팩토링 후보 — `docs/payment-cancellation-recovery.md` 참조)

## Package Structure

패키지는 행위자 기준으로 나뉜다. `user`(사용자 진입점)와 `admin`(관리자 진입점)은 서로를 모르고,
`core`(공유 커널)는 엔티티·상태 기계·정합성 조각·시스템 동작(스케줄러)을 담아 어느 행위자도 모른다.
이 경계는 `ActorBoundaryArchTest`(ArchUnit)가 빌드에서 강제한다.

```text
user/controller
  PaymentController.java          사용자 API (ready/confirm/refund/조회)
user/service
  PaymentService.java             사가 오케스트레이터 (@Transactional 아님)
  PaymentQueryService.java        내 결제 조회
  PaymentConfirmOutcome.java      confirm 응답(HTTP 상태 분기) 래퍼
  PaymentRefundOutcome.java       refund 응답 래퍼

admin/controller
  PaymentRecoveryController.java  운영 API (복구 트리거/대상·실패 이력·수동 검토 조회)
admin/service
  PaymentRecoveryQueryService.java  복구 대상·실패 이력·수동 검토 조회와 PG/로컬 대조

core/payment
  Payment.java                    엔티티 + 상태 기계
  PaymentStatus.java
  PaymentProvider.java
  PaymentCancellationType.java    취소 목적 (USER_REFUND / FULFILLMENT_COMPENSATION)
  PaymentRepository.java
  PaymentTransactionService.java  REQUIRES_NEW 상태 전이 조각
  PaymentConfirmOperation.java    트랜잭션 경계를 넘어 나르는 스냅샷
  PaymentConfirmRequest.java      core가 소비하는 confirm 요청 계약
  PaymentRefundOperation.java     환불용 스냅샷
  TossCardCompany.java            카드사 코드 → 표시명 매핑

core/payment/failure
  PaymentFailure.java             실패 이력 엔티티
  PaymentFailureType.java
  PaymentFailureRepository.java

core/payment/gateway
  PaymentGateway.java             외부 PG 계약(인터페이스)
  PaymentConfirmResult.java
  PaymentCancelResult.java
  PaymentLookupResult.java
  PaymentGatewayStatus.java
  PaymentMethodDetails.java       결제 수단/카드 스냅샷

core/payment/client
  TossPaymentClient.java          PaymentGateway 구현체 (Toss HTTP 요청 DTO 포함)

core/payment/recovery
  PaymentRecoveryService.java     스케줄러 + 운영 API 복구 실행 로직
  PaymentRecoveryScheduler.java   @Scheduled(60초) 진입점
  PaymentRecoveryResult.java      복구 배치 결과(scanned/recovered/failed)
```

- `PaymentService`: 결제 유스케이스를 조율합니다. (사가 오케스트레이터, 자체 트랜잭션 없음)
- `PaymentTransactionService`: 결제 상태 변경과 실패 기록을 짧은 별도 트랜잭션(REQUIRES_NEW)으로 저장합니다.
- `PaymentGateway`: 결제 도메인이 외부 PG에 기대하는 계약입니다.
- `TossPaymentClient`: Toss Payments HTTP API 호출 구현체입니다.
- `PaymentFailure`: 결제 처리 중 발생한 실패 이력을 저장합니다.
- `PaymentRecoveryService`: 중간에 멈춘 결제를 스케줄러(자동)와 운영 API(수동)로 복구합니다.

## Ready

결제 준비 API는 선점된 예약을 확인하고 결제 대기 상태를 만듭니다.

```text
POST /payments/toss/ready
```

흐름:

```text
Reservation HOLD 검증
동일 예약의 기존 활성 결제 조회
기존 READY가 있으면 paymentId/orderId/amount 재사용
없으면 Payment READY 생성
Toss 결제창에 필요한 clientKey/orderId/amount 반환
```

네트워크에서 최초 응답만 유실된 경우 동일 요청은 기존 `READY` 결제를 200으로 다시 반환합니다.
기존 결제가 `CONFIRMING` 이상으로 진행됐거나, 기존 `READY`의 회원·금액·PG가 현재 checkout과
다르면 재사용하지 않고 오류로 처리합니다. 예약 행 비관적 잠금으로 동시 ready 요청의 중복 생성도 막습니다.

## Confirm

결제 승인 API는 Toss 승인 후 예약을 확정합니다.

```text
POST /payments/toss/confirm
```

정상 흐름:

```text
Payment READY
Reservation HOLD
  -> Payment CONFIRMING + Reservation PAYMENT_PENDING
  -> Toss confirm 요청
  -> Payment APPROVED
  -> Reservation RESERVED + ScheduleSeat RESERVED
```

`CONFIRMING`/`APPROVED` 저장은 `PaymentTransactionService`에서 별도 트랜잭션으로 처리합니다.
승인 시작 시 예약을 `PAYMENT_PENDING`으로 바꿔 예약 만료 스케줄러가 결제 진행 중인 선점을
`EXPIRED`로 풀지 못하게 합니다. `PAYMENT_PENDING` 진입 시 이미 선점 만료 검증을 통과했으므로,
Toss 승인 왕복 중 `holdExpiredAt`이 지나더라도 예약 확정 단계에서는 만료를 다시 검사하지 않습니다.
Toss confirm 요청 중 프로세스가 종료되거나 결과가 불명확하면,
`CONFIRMING` 복구 스케줄러가 Toss 결제 조회로 실제 승인 여부를 확인합니다.

Toss HTTP 호출은 연결 3초, 응답 읽기 5초의 상한을 둡니다. timeout이나 연결 단절은 명시적 실패가
아니라 PG 조회로 실제 결과를 대조합니다. 취소 조회가 `CANCELED`면 로컬 후처리를 계속하고, 아직
`DONE`이면 최초 요청과 같은 멱등키로 취소 결과를 다시 받습니다. 조회까지 불명확하면 `CANCELING`을
유지하고 202 또는 복구 스케줄러로 넘깁니다. timeout만으로 `CONFIRM_FAILED`나 `CANCEL_FAILED`를
확정하지 않습니다.

동일한 `memberId + orderId + paymentKey + amount`로 confirm이 재호출되면 PG 승인을 중복 호출하지
않습니다. 이미 `APPROVED`면 예약 확정만 멱등하게 재개하고, `CONFIRMING`이면 PG 조회에서 `DONE`이
확인된 경우에만 승인·예약 확정을 이어갑니다. 첫 승인 요청과 경합 중인 즉시 조회에서는
`NOT_FOUND`도 일시적일 수 있으므로, `DONE` 이외의 결과는 상태를 되돌리지 않고 202로 유지합니다.
기존 결제와 `paymentKey` 또는 금액이 다른 재요청은 거절합니다.

## Fulfillment Failure

Toss 승인은 성공했지만 내부 예약 확정이 실패할 수 있습니다. 이때 **원인이 일시적인지 영구적인지에 따라
처리가 갈립니다.** 이미 과금된 결제를 되돌리는 일이므로 되돌릴 필요가 없는 경우까지 취소하지 않습니다.

### 일시적 오류 — 자동 복구에 맡깁니다

`TransientDataAccessException`(DB lock timeout, deadlock 등)은 몇 초 뒤면 해소되는 경우가 많습니다.
짧은 즉시 재시도(최대 3회, 100ms 간격)가 소진돼도 **보상 취소하지 않고** 결제를 `APPROVED`,
예약을 `PAYMENT_PENDING`으로 남깁니다.

```text
APPROVED (유지)
  -> 실패 이력만 기록
  -> recoverStuckApprovals 가 백오프 재시도 (1~15분)
  -> 예약 RESERVED + 좌석 RESERVED
```

`finalizeApprovedPayment`는 예약이 이미 `RESERVED`면 그대로 반환하므로 멱등입니다.
즉시 경로의 성공 여부가 불확실해도 복구 스케줄러가 다시 돌려 중복 확정이 생기지 않습니다.

재시도 상한(5회)을 넘기면 자동 처리에서 빠지고 `manualReviewRequired`로 사람 개입을 기다립니다.
자동 환불하지 않습니다.

### 영구 오류 — 즉시 보상 취소합니다

예약 상태 변경 불가처럼 재시도해도 달라지지 않는 비즈니스 오류는 결제만 성공한 상태를 남기지 않고
즉시 취소합니다.

```text
APPROVED
  -> CANCELING (cancellationType = FULFILLMENT_COMPENSATION)
  -> 결제 CANCELED + 예약 CANCELED + 좌석 AVAILABLE
```

PG 취소가 성공했지만 로컬 보상 마무리가 실패하면 결제는 `CANCELING`에 남고, 복구 스케줄러가
`FULFILLMENT_COMPENSATION` 목적에 맞춰 다시 마무리합니다.

이 분기는 즉시 `confirm` 경로와 PG 예외 후 조회 복구 경로(`recoverConfirmingAfterGatewayException`),
그리고 복구 스케줄러(`recoverStuckApprovals`)에 동일하게 적용됩니다.

판단 기준은 `PaymentFailureClassifier` 한 곳에만 둡니다. 예전에는 각 경로가 따로 `catch` 절을 갖고
있었고, 그 탓에 같은 예외를 즉시 경로는 보상 취소로, 복구 경로는 재시도로 처리했습니다. 이미
승인(과금)된 결제를 되돌리는 판단이라 경로별로 어긋나면 사용자 돈이 걸립니다. 분류를 넓히거나
바꿀 때도 이 클래스만 고치면 모든 경로에 함께 반영됩니다.

### confirm 응답 규약

예약 확정까지 끝났는지에 따라 HTTP 상태가 갈립니다. Payment 상태는 두 경우 모두 `APPROVED`라
본문만으로는 구분되지 않기 때문입니다.

```text
200 OK        결제 승인 + 예약 확정까지 완료
202 ACCEPTED  PG 승인 확인 또는 예약 확정이 진행 중
```

응답 본문 형식은 두 경우가 같습니다. 클라이언트는 202를 받으면 `GET /reservations/{reservationId}`를
폴링해 `RESERVED` 전환을 확인합니다. 본문의 결제 상태는 PG 승인 확인 중이면 `CONFIRMING`, 승인 후
예약 확정 복구 중이면 `APPROVED`입니다. 202를 실패로 처리하면 안 됩니다.

## Cancel Failure

보상 취소까지 실패하면 상태와 실패 이력을 남깁니다.

```text
CANCELING
  -> CANCEL_FAILED
```

`CANCEL_FAILED`는 자동 재처리하지 않고 수동 운영 처리 영역으로 둡니다. 운영자가 PG 상태를 확인한 뒤
`POST /admin/payments/recovery/{paymentId}/resume-cancel`로 재개하면 최초 취소와 같은 고정
`Idempotency-Key`를 사용합니다. 키가 없는 과거 데이터는 결과 대조 없이 안전하게 재시도할 수 없어 거절합니다.

## Refund

결제 완료(RESERVED) 예약을 사용자가 취소하면 환불 API가 PG 취소와 예약 환불 처리를 함께 수행합니다. 결제 전(HOLD) 취소는 `cancel`이, 결제 후(RESERVED) 취소는 `refund`가 담당합니다.

```text
POST /payments/toss/refund     body: { reservationId }
```

정상 흐름:

```text
APPROVED
  -> CONFIRMING 단계 없이 곧바로 CANCELING   (startRefund)
  -> Toss cancel 요청
  -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE   (finalizeRefund)
```

`confirm`과 동일하게 `refund`는 외부 PG 호출을 트랜잭션 밖에 둡니다. PG 취소 성공 뒤 로컬 정합성
마무리(`Payment CANCELED + Reservation REFUNDED + ScheduleSeat AVAILABLE`)는 한 트랜잭션으로 처리합니다.

동일 예약의 환불 재요청은 결제 상태에 따라 멱등하게 응답합니다.

```text
APPROVED + RESERVED   -> 첫 요청만 CANCELING 전환 후 PG 취소 호출
CANCELING             -> PG 취소를 중복 호출하지 않고 202
CANCELED + REFUNDED   -> 기존 완료 결과로 200
CANCEL_FAILED         -> 자동 재취소하지 않고 수동 검토 오류
```

환불 시작과 로컬 마무리 모두 결제 행을 먼저, 예약 행을 다음으로 잠가 재요청·복구 경합의 잠금 순서를
통일합니다. `CANCELING`을 안전하게 PG에 재호출하는 기능은 고정 멱등키 도입 후 복구 경로가 담당합니다.

순서 원칙:

```text
환불 성공 전까지 좌석을 풀지 않는다.
Toss 취소가 성공한 뒤에만 예약 REFUNDED + 좌석 AVAILABLE로 전환한다.
Toss 취소가 실패하면 CANCEL_FAILED와 실패 이력을 남기고 좌석/예약은 그대로 둔다. (돈을 돌려주지 못했으면 좌석도 풀지 않는다)
```

취소 API의 HTTP 성공만으로 로컬 환불을 확정하지 않습니다. 반환된 Payment 객체의
`paymentKey`·`orderId`·`totalAmount`가 로컬 결제와 일치하고 최종 상태가 전액 취소인 `CANCELED`일
때만 후처리합니다. `PARTIAL_CANCELED` 등 다른 상태는 전액 환불 완료로 인정하지 않습니다. 이 검증은
일반 환불, 예약 확정 실패 보상 취소, 복구 취소가 모두 같은 경로를 사용합니다.

`CANCELING`은 PG 취소 진행 상태일 뿐 취소 목적을 설명하지 못합니다. 사용자 환불과 예약 확정 실패 보상 취소는
로컬 후처리가 다르므로 `Payment.cancellationType`으로 목적을 구분합니다.

```text
USER_REFUND
  -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE

FULFILLMENT_COMPENSATION
  -> 예약 HOLD면 결제 CANCELED + 예약 CANCELED + 좌석 AVAILABLE
  -> 예약이 이미 EXPIRED/CANCELED면 결제만 CANCELED로 마무리하고 좌석/Redis 키는 건드리지 않음
```

상태 검증:

```text
RESERVED가 아닌 예약은 환불할 수 없다. (Only reserved reservation can be refunded.)
APPROVED 결제가 없으면 환불할 수 없다. (Approved payment not found.)
회차 시작 시각 이후에는 사용자 환불을 시작할 수 없다. (Refund is not allowed after the event has started.) 409
  - 시작 시각과 같은 순간부터 차단한다. 판정은 startRefund 트랜잭션 안에서 서버 시각으로 한다.
  - 시작 전에 시작된 환불의 재요청(CANCELING·CANCELED)은 시각과 무관하게 이어서 처리한다.
  - 관리자 수동 환불과 예약 확정 실패 보상 취소는 이 규칙을 적용하지 않는다.
이미 환불된 예약을 다시 환불 요청하면 기존 `CANCELED` 결과를 반환하므로 성공 응답 유실 후에도
사용자에게 실제 환불 결과가 전달됩니다.
```

남은 한계:

```text
Toss 취소 성공 후 로컬 마무리(결제/예약/좌석)가 일시적 DB 오류로 끝까지 실패하면,
트랜잭션이 롤백되어 결제는 CANCELING에 남는다. 복구 스케줄러가 cancellationType을 기준으로
사용자 환불과 보상 취소를 나눠 다시 마무리한다.
```

## Recovery

복구 스케줄러는 세 종류의 장기 체류 상태를 처리합니다.

```text
CONFIRMING
  -> Toss 조회 결과 DONE이면 APPROVED 전환 후 예약 확정
  -> Toss 조회 결과 ABORTED/EXPIRED/CANCELED/NOT_FOUND면 CONFIRM_FAILED + 예약 HOLD 복원
  -> Toss 조회 실패 또는 결과 불명확이면 상태 유지 후 다음 실행에서 재시도

APPROVED
  -> 예약이 PAYMENT_PENDING이고 확정 가능하면 RESERVED로 확정
  -> 예약 확정이 불가능하면 FULFILLMENT_COMPENSATION 취소로 보상

CANCELING
  -> payment.cancellationType 기준으로 USER_REFUND 또는 FULFILLMENT_COMPENSATION 후처리
```

### 복구 재시도 제어 (백오프·상한)

복구 재시도 상태는 감사 이력(`payment_failure`)과 분리해 `Payment`에 둔다.

```text
Payment.recoveryRetryCount    복구 시도 실패 누적
Payment.nextRecoveryAt        다음 재시도 가능 시각(백오프). null이면 최초 나이 가드 대상
Payment.manualReviewRequired  자동 재시도 한도 초과/판단 불가 → 자동 대상에서 제외, 사람 개입 대기
Payment.recoveryToken         현재 복구 작업자 UUID. 외부 API에는 노출하지 않음
Payment.recoveryLeaseUntil    선점 만료 시각. 만료 후 다른 작업자가 인계 가능
```

스케줄러 선택 규칙 (`findRecoverable`):

```text
- manualReviewRequired = true 는 제외
- 유효한 recovery lease가 있으면 다른 작업자는 제외
- 최초로 멈춘 건(nextRecoveryAt IS NULL): 나이 가드(updatedAt < ageCutoff)로만 집는다
  (진행 중인 정상 흐름을 오인해 건드리지 않기 위함)
- 한 번 시도한 건: 백오프 시각(nextRecoveryAt <= now)이 지나야 다시 집는다
```

대상을 조회한 각 작업자는 결제 행 비관적 잠금 안에서 30초 lease와 UUID token을 설정합니다. 같은 결제를
동시에 고른 스케줄러·관리자 실행 중 하나만 claim에 성공합니다. 성공·백오프 갱신도 token 소유권을
검증한 뒤 claim을 해제하며, 작업자가 종료되면 lease 만료 후 다른 실행이 인계합니다.

local MariaDB 연결은 세션별 `innodb_lock_wait_timeout=3초`, JPA 비관적 락 timeout 3초, 일반 query
timeout 5초를 사용합니다. Hikari 풀 연결 획득도 5초로 제한합니다. 따라서 DB 잠금 한 번이 30초 복구
lease를 소진하기 전에 실패해 즉시 재시도 또는 복구 잡으로 넘어갑니다.

실패/성공 처리:

```text
실패 1회 -> recoveryRetryCount++ , nextRecoveryAt = now + backoff(count)   (지수, 상한 있음)
한도 도달 -> CANCELING            : CANCEL_FAILED 로 이탈 (수동 운영 처리)
             CONFIRMING/APPROVED  : manualReviewRequired=true 로 이탈
성공     -> recoveryRetryCount/nextRecoveryAt 초기화 + 해당 결제 미해결 payment_failure 를 resolved 처리
```

기본값(튜닝 대상): 최대 재시도 5회, 백오프 1분 시작·지수 증가·상한 15분.

`CANCEL_FAILED`는 PG 취소 호출 자체가 반복 실패한 상태라 **자동 재구동은 하지 않는다**(수동 운영 처리 영역).
운영 재개 API는 저장된 고정 멱등키가 있는 건만 `CANCEL_FAILED -> CANCELING`으로 되돌려 기존 취소 작업을
이어간다. 자세한 설계는
`docs/payment-cancellation-recovery.md` §3.4·§8.5 참조.

## Status

```text
READY
CONFIRMING
APPROVED
CANCELING
CANCELED
CONFIRM_FAILED
CANCEL_FAILED
```

상태 의미:

- `READY`: 결제 준비 완료
- `CONFIRMING`: PG 승인 처리 중
- `APPROVED`: PG 결제 승인 완료
- `CANCELING`: PG 취소 처리 중
- `CANCELED`: 결제 취소 완료
- `CONFIRM_FAILED`: PG 승인 실패
- `CANCEL_FAILED`: PG 취소 실패

### State Machine

`Payment.java`의 전이 메서드가 상태를 바꾸는 유일한 통로다. (엔티티 밖에서 status를 직접 세팅하지 않는다)

```text
        ready()              confirming()          approve()
 (신규) ───────▶ READY ───────────────▶ CONFIRMING ─────────▶ APPROVED ──(정상 끝: 예약 RESERVED)
                  │                         │                     │
         cancel() │                confirmFail()                  │ canceling(USER_REFUND)          : 사용자 환불
                  ▼                         ▼                     │ canceling(FULFILLMENT_COMPENSATION): 예약 확정 실패 보상
               CANCELED              CONFIRM_FAILED               ▼
              (환불/취소 완료)       (승인 실패,               CANCELING ◀──────────────┐
                  ▲                   예약 HOLD 복원)              │                     │ canceling() 재개
                  │              cancel()                          │ cancelFail()        │ (운영자 resume-cancel)
                  └────────────────────────────────────────────────┤                     │
                                                                   ▼                     │
                                                             CANCEL_FAILED ──────────────┘
                                                           (수동 운영 처리)
```

취소 목적은 상태가 아니라 `cancellationType`으로 구분한다. 확정 실패 보상 취소는 `FULFILLMENT_COMPENSATION`,
사용자 환불은 `USER_REFUND`이며, 마무리 시 예약을 각각 `CANCELED`와 `REFUNDED`로 정리한다.

전이 규칙:

| 메서드 | 허용 이전 상태 | 결과 | 비고 |
|---|---|---|---|
| `confirming()` | READY | CONFIRMING | PG 승인 시작, 중복 승인 잠금 |
| `approve()` | CONFIRMING | APPROVED | 같은 paymentKey면 멱등 |
| `confirmFail()` | CONFIRMING | CONFIRM_FAILED | 같은 paymentKey면 멱등 |
| `canceling()` | APPROVED / CANCEL_FAILED | CANCELING | `cancellationType` 지정 필수. CANCEL_FAILED에서는 기존 멱등키로 재개 |
| `cancel()` | READY / CANCELING | CANCELED | 최종 상태 |
| `cancelFail()` | CANCELING | CANCEL_FAILED | 수동 운영 처리 영역 |

## Failure History

`payment.status`는 결제의 현재 상태를 나타냅니다.

`payment_failure`는 실패 원인과 재처리 추적을 위한 이력을 저장합니다.

```text
payment_failure
  id
  payment_id
  type
  message
  retry_count
  resolved
  created_at
  updated_at
```

실패 타입:

```text
CONFIRM_FAILED      PG 승인 요청/검증 실패
FULFILLMENT_FAILED  승인 후 예약/좌석 확정 실패
CANCEL_FAILED       PG 취소 호출 자체가 실패
RECOVERY_FAILED     복구 작업 중 조회/상태 전이/로컬 후처리 실패
```

실패 이력을 저장하고, 자동 복구 상한에 도달한 취소 건은 `CANCEL_FAILED` 상태로 남깁니다. 자동 재처리는
하지 않으며 운영자가 PG 상태를 확인한 뒤 같은 멱등키로 명시적으로 재개합니다.

이력과 재시도 제어의 분리:

- `payment_failure`는 **append-only 감사 이력**이다. 실패마다 원인·시각을 한 행으로 남기며, 재시도 횟수의
  기준 데이터로 쓰지 않는다. (`retry_count` 컬럼은 authoritative 카운터가 아니다)
- 재시도 카운트·백오프·사람 개입 여부는 `Payment`(`recoveryRetryCount`/`nextRecoveryAt`/`manualReviewRequired`)에
  둔다. "복구 재시도 제어" 절 참조.
- 복구가 성공하면 해당 결제의 미해결 `payment_failure` 행은 `resolved=true`로 일괄 종결한다. 재시도 상한이
  있으므로 한 인시던트당 이력 행은 무한히 쌓이지 않는다.

## Payment Ledger

`payment_ledger_entry`는 결제의 현재 상태가 아니라 실제 금액 변동을 append-only로 기록한다.

- `APPROVAL`: `markApproved`가 `Payment`를 `APPROVED`로 바꾸는 같은 트랜잭션에서 기록한다.
- `REFUND`: 사용자 환불·자동 보상 취소·관리자 수동 환불의 로컬 마무리와 같은 트랜잭션에서 기록한다.
- 금액은 양수로 저장하고 집계할 때 `APPROVAL`은 더하고 `REFUND`는 뺀다.
- `payment_id + entry_type`과 `operation_key` 두 고유 제약으로 재시도·동시 실행의 중복 기록을 막는다.
- PG 승인/취소 후 원장 저장이 실패하면 로컬 상태 전이도 롤백되어 기존 복구 흐름이 다시 처리한다.
- 결제 수단·PG사·주문 ID·취소 유형을 원장에 스냅샷으로 남긴다.

관리자 `GET /admin/payment-ledger-entries?entryType=` 조회는 `PAYMENT_LEDGER_VIEW` 권한을 요구한다.
기존 결제 상태를 원장으로 소급 생성하지 않으며 배포 이후 확정되는 승인·환불부터 기록한다.

## Sales Aggregation

매출은 변경 가능한 `payment.status`가 아니라 append-only 원장을 기준으로 계산한다. 조회 기간은
요청한 시작일 00:00 이상, 종료일 다음 날 00:00 미만으로 적용해 양 끝 날짜를 모두 포함한다.

- 승인 금액은 `APPROVAL` 합계, 환불 금액은 `REFUND` 합계다.
- 순매출은 `승인 금액 - 환불 금액`이다.
- 이벤트·회차 집계는 원장에서 예약과 회차를 거쳐 상품 정보를 연결한다.
- 결제 수단 집계는 원장에 저장된 PG사와 결제 수단 스냅샷을 함께 묶는다.
- 합계와 그룹별 금액·건수는 애플리케이션에서 전건을 읽지 않고 DB 집계 쿼리로 계산한다.

관리자 `GET /admin/sales-summary?from=&to=&groupBy=` 조회는 `SALES_VIEW` 권한을 요구하며,
`groupBy`는 `EVENT`, `SCHEDULE`, `PAYMENT_METHOD` 중 하나다.

## Operator API

운영자가 스케줄러를 기다리지 않고 상태를 확인·개입하는 관리자 API. 조회는
`PAYMENT_RECOVERY_VIEW`, 수동 실행은 `PAYMENT_RECOVERY_EXECUTE` 권한을 요구한다.

```text
POST /admin/payments/recovery/cancelations?minAgeSeconds=  CANCELING 복구 수동 트리거 (ADMIN)
POST /admin/payments/recovery/{paymentId}/resume-cancel  CANCEL_FAILED 한 건을 동일 멱등키로 재개 (ADMIN)
POST /admin/payments/recovery/{paymentId}/sync-confirming  수동 검토 CONFIRMING을 PG 조회 기준으로 종결 (ADMIN)
POST /admin/payments/recovery/{paymentId}/retry-finalize  수동 검토 APPROVED의 예약 확정 재시도 (ADMIN)
POST /admin/payments/recovery/{paymentId}/manual-refund  최종 수동 환불(보상 취소), 사유 필수 (ADMIN)
GET  /admin/payments/recovery/targets?status=&minAgeSeconds=  장기 체류 결제(CANCELING/APPROVED) 목록 (ADMIN)
GET  /admin/payments/recovery/failures?resolved=  실패 이력 목록 (ADMIN)
GET  /admin/payments/recovery/manual-reviews  수동 검토 대기(manualReviewRequired) 결제 목록 (ADMIN)
GET  /admin/payments/recovery/{paymentId}/gateway-comparison  단건 PG/로컬 상태 대조 (ADMIN)
GET  /admin/payments/{paymentId}/reconciliation  일반 결제 단건 PG 대사 (ADMIN)
```

PG/로컬 상태 대조는 수동 검토 대기(`manualReviewRequired`) 또는 `CANCEL_FAILED` 결제만 허용하는
조회 전용 API다. 로컬 결제·예약 상태, 미해결 실패 이력과 PG 조회 결과(paymentKey/orderId/금액 일치
여부)를 함께 반환하며, 어떤 상태도 바꾸지 않는다. PG 조회가 실패해도 오류로 끝내지 않고
`lookupOutcome`(`FOUND`/`NOT_FOUND`/`LOOKUP_UNCERTAIN`/`PAYMENT_KEY_MISSING`)으로 구분해 로컬 상태는
항상 보여준다. 처리 방향(상태 동기화·확정 재시도·수동 환불) 판단은 운영자에게 남긴다.

일반 단건 대사는 결제 원장 화면에서 선택한 모든 결제에 사용할 수 있는 조회 전용 API다.
결제키·주문번호·금액과 로컬 결제 상태에 기대되는 PG 상태를 비교해 최종 `matched`를 반환한다.
복구 대상 제한과 상태 변경 기능은 없으며 `PAYMENT_RECONCILIATION_VIEW` 권한을 별도로 요구한다.

수동 개입 3종은 대조 결과를 본 운영자가 결제를 종결하는 액션이다. 스케줄러 복구와 달리 백오프를
걸지 않고, 실패하면 실패 이력만 남긴 채 수동 검토 상태를 유지해 운영자가 다음 액션을 고른다.

- `sync-confirming`: 수동 검토 `CONFIRMING` 전용. PG `DONE`이면 승인·예약 확정까지, 승인
  실패/없음이면 `CONFIRM_FAILED` 전환과 예약 HOLD 복원까지 종결한다. 조회가 불명확하면 아무
  상태도 바꾸지 않고 `PG_UNCERTAIN`으로 응답한다.
- `retry-finalize`: 수동 검토 `APPROVED` + 예약 `PAYMENT_PENDING` 전용. 확정 성공 시 수동 검토를
  종결하고, 실패하면 `FINALIZE_FAILED`로 응답해 운영자가 재시도 또는 수동 환불을 선택한다.
- `manual-refund`: 수동 검토 `APPROVED`(재실행 시 보상 `CANCELING` 포함) 전용.
  보상 취소(`FULFILLMENT_COMPENSATION`)의 고정 멱등키를 재사용해 중복 실행에도 PG에는 같은 취소
  요청이다. 이미 완료된 건은 기존 결과로 멱등 응답하고, PG 취소 실패는 `CANCEL_FAILED`로 남겨
  resume-cancel 흐름에 접속한다. 예약이 `RESERVED`면 거절하고 일반 환불 API로 안내한다. 사유는
  필수이며 처리 전 상태·결과와 함께 감사 로그에 남는다.

## Implementation Status

### 구현 완료

- 준비·승인·환불 재요청 멱등 처리와 결제별 고정 취소 멱등키
- `CONFIRMING`·`APPROVED`·`CANCELING` 자동 복구와 관리자 수동 실행
- 취소 응답의 `paymentKey`·`orderId`·`totalAmount`·최종 상태 대조
- 취소 timeout 후 PG 조회: `CANCELED` 종결, `DONE` 동일 멱등키 재취소, 그 외 상태 유지
- 예약 확정 transient 오류는 `APPROVED + PAYMENT_PENDING`으로 유지한 뒤 자동 복구
- 영구 예약 확정 오류는 보상 취소(`CANCELING`, `FULFILLMENT_COMPENSATION`)로 종결
- 예약·좌석 확정과 환불·보상 취소 모두 DB 커밋 이후, 선점 시 저장한 소유권 토큰이 Redis 값과 일치할 때만 선점 키 삭제
- 재시도 횟수·지수 백오프·상한과 `manualReviewRequired` 자동 대상 이탈
- `CANCEL_FAILED`의 관리자 수동 재개와 관리자 작업 감사 로그
- 복구 성공 시 미해결 `payment_failure` 종결
- 30초 lease·UUID token 기반 복구 claim과 token 소유권 검증
- H2와 MariaDB 11.4에서 동시 claim 시 단일 작업자 성공 검증
- Toss connect 3초/read 5초, local DB lock 3초, JPA query 5초, Hikari 획득 5초 상한
- 승인·복구·보상 취소·수동 검토 메트릭
- `manualReviewRequired` 결제 목록 조회와 단건 PG/로컬 상태 대조(조회 전용)
- 수동 개입 3종(sync-confirming·retry-finalize·manual-refund)과 사유 포함 감사 로그
- 승인·환불 append-only 원장, 작업 키·결제/유형 고유 제약과 관리자 원장 조회
- 기간 합계와 이벤트·회차·결제 수단별 DB 매출 집계 및 관리자 대시보드 API
- 일반 결제의 로컬·Toss 단건 대사와 원장 화면 결과 표시

### 남아 있는 운영 설계

- 자동 복구에서 이탈한 결제와 보상 취소는 현재 Prometheus 지표로 추이를 확인한다.
  운영 배포를 결정하면 Alertmanager 등 장애 알림 연결을 다시 검토한다.

구현 우선순위와 다음 작업의 단일 기준은 `docs/todo.md`의 **다음 구현 순서**를 따른다.

`CANCEL_FAILED` 자동 재구동은 구현 대상이 아니다. PG 취소 호출이 반복 실패한 상태이므로 운영자가
Toss 상태를 확인한 뒤 저장된 동일 멱등키로 수동 재개한다. Toss 실결제 응답, 이미 취소된 결제,
스케줄러·수동 복구·다중 인스턴스 중복 실행은 `docs/manual-verification.md`에서 관리한다.

## Reservation Status During Payment

결제 중 예약 상태 의미:

- `HOLD`: 좌석을 임시 선점했고 결제 가능 시간이 남아 있음
- `PAYMENT_PENDING`: PG 승인 처리 중이라 만료 스케줄러가 건드리면 안 됨
- `RESERVED`: 결제 승인과 좌석 확정 완료
- `EXPIRED`: 선점 시간이 지나 자동 해제됨
- `CANCELED`: 결제 전 취소 또는 보상 취소로 선점 해제됨
- `REFUNDED`: 결제 후 환불 완료


### 2026-09-07 검증 결함 보강

- ready는 회차 및 상위 이벤트가 활성일 때만 허용한다. 기존 HOLD도 다시 검사한다.
- 202는 CONFIRMING 또는 APPROVED일 수 있다. 화면은 결제 상세와 예약 상태를 조회하며,
  승인 불명확·조회 오류·대기 제한 경과를 결제 성공으로 표시하지 않는다.
- 복구 상태 전이의 행 락 획득 후 EntityManager.refresh로 OSIV 후보 캐시를 갱신한다.
  선점 시 최소 나이/nextRecoveryAt, 상태, 수동 검토, lease, APPROVED의 PAYMENT_PENDING 예약을 재확인한다.
  실패 횟수 갱신과 성공 처리도 최신 token 소유권 검증 뒤 수행한다.
- 실제 두 인스턴스 실패/성공 복구 결과는 `direct-verification-20260907.md`의 수정 후 재검증 절을 따른다.
- 처리 중 lease가 만료되어 다른 작업자가 claim을 가져간 건은 `PaymentRecoveryClaimLostException`으로 구분한다.
  복구 루프는 이 건만 건너뛰고(실패 이력·백오프·메트릭 미기록) 나머지를 계속 처리하며, 결과의 `claimLost`로 집계한다.
- claim은 후보 전체를 일괄로 잡지 않고 각 건을 처리하기 직전에 잡는다. lease 30초가 한 건의 처리 시간만 감당하면 되므로
  PG 장애로 건당 수 초가 걸려도 뒤쪽 건의 lease가 처리 전에 만료되지 않는다.
- 결제 상태 `FULFILLMENT_FAILED`를 제거했다(2026-09-07). 확정 실패 보상은 APPROVED에서 곧바로
  CANCELING(`FULFILLMENT_COMPENSATION`)으로 전환하며, 실패 이력 타입 `FULFILLMENT_FAILED`는 그대로 남긴다.
  구버전 데이터 편입용 `recoverStuckFulfillmentFailures`도 함께 삭제했다.
- OSIV는 모든 프로필에서 끈다(`spring.jpa.open-in-view: false`). 켜져 있으면 HTTP 요청이 EntityManager 하나를
  공유해 REQUIRES_NEW 상태 전이가 캐시된 엔티티를 받는다. refresh 방어는 설정과 별개로 유지한다.
