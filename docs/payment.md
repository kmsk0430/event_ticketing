# Payment Flow

결제 도메인은 Toss Payments 테스트 API를 기준으로 결제 준비, 승인, 예약 확정, 실패 보상 처리를 담당합니다.

## Package Structure

```text
domain/payment
  Payment.java
  PaymentStatus.java
  PaymentProvider.java
  PaymentRepository.java
  PaymentService.java
  PaymentTransactionService.java
  PaymentFailure.java
  PaymentFailureType.java
  PaymentFailureRepository.java
  PaymentConfirmOperation.java

domain/payment/gateway
  PaymentGateway.java
  PaymentConfirmResult.java
  PaymentCancelResult.java
  PaymentLookupResult.java
  PaymentGatewayStatus.java

domain/payment/client
  TossPaymentClient.java
```

- `PaymentService`: 결제 유스케이스를 조율합니다.
- `PaymentTransactionService`: 결제 상태 변경과 실패 기록을 짧은 별도 트랜잭션으로 저장합니다.
- `PaymentGateway`: 결제 도메인이 외부 PG에 기대하는 계약입니다.
- `TossPaymentClient`: Toss Payments HTTP API 호출 구현체입니다.
- `PaymentFailure`: 결제 처리 중 발생한 실패 이력을 저장합니다.

## Ready

결제 준비 API는 선점된 예약을 확인하고 결제 대기 상태를 만듭니다.

```text
POST /payments/toss/ready
```

흐름:

```text
Reservation HOLD 검증
중복 결제 검증
Payment READY 생성
Toss 결제창에 필요한 clientKey/orderId/amount 반환
```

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
`EXPIRED`로 풀지 못하게 합니다. Toss confirm 요청 중 프로세스가 종료되거나 결과가 불명확하면,
`CONFIRMING` 복구 스케줄러가 Toss 결제 조회로 실제 승인 여부를 확인합니다.

## Fulfillment Failure

Toss 승인은 성공했지만 내부 예약 확정이 실패할 수 있습니다.

예시:

- DB lock timeout
- deadlock
- 예약 상태 변경 실패
- 좌석 상태 변경 실패
- Redis 삭제 실패

이 경우 결제만 성공한 상태를 유지하지 않고 즉시 결제 취소를 시도합니다.

```text
APPROVED
  -> FULFILLMENT_FAILED
  -> CANCELING
  -> 결제 CANCELED + 예약 CANCELED + 좌석 AVAILABLE
```

예약 확정은 일시적인 DB 오류에 대해 짧게 즉시 재시도합니다. 비즈니스 상태 오류는 재시도하지 않고 실패 처리합니다.
PG 취소가 성공했지만 로컬 보상 마무리가 실패하면 결제는 `CANCELING`에 남고, 복구 스케줄러가
`FULFILLMENT_COMPENSATION` 목적에 맞춰 다시 마무리합니다.

## Cancel Failure

보상 취소까지 실패하면 상태와 실패 이력을 남깁니다.

```text
CANCELING
  -> CANCEL_FAILED
```

`CANCEL_FAILED`는 현재 자동 재처리하지 않고 수동 운영 처리 영역으로 둡니다.
재시도 상한, 백오프, PG 멱등성 정책이 정해지면 후속 작업에서 자동 재처리를 검토합니다.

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

순서 원칙:

```text
환불 성공 전까지 좌석을 풀지 않는다.
Toss 취소가 성공한 뒤에만 예약 REFUNDED + 좌석 AVAILABLE로 전환한다.
Toss 취소가 실패하면 CANCEL_FAILED와 실패 이력을 남기고 좌석/예약은 그대로 둔다. (돈을 돌려주지 못했으면 좌석도 풀지 않는다)
```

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
이미 환불된 예약을 다시 환불 요청하면 RESERVED가 아니므로 환불 전에 막힌다. (멱등)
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

`CANCEL_FAILED`는 PG 취소 호출 자체가 실패한 상태라 현재 자동 복구하지 않습니다. 재시도 상한,
백오프, Toss 멱등성 검증이 정해지면 후속 작업에서 재처리 정책을 추가합니다.

## Status

```text
READY
CONFIRMING
APPROVED
FULFILLMENT_FAILED
CANCELING
CANCELED
CONFIRM_FAILED
CANCEL_FAILED
```

상태 의미:

- `READY`: 결제 준비 완료
- `CONFIRMING`: PG 승인 처리 중
- `APPROVED`: PG 결제 승인 완료
- `FULFILLMENT_FAILED`: 결제는 승인됐지만 내부 예약 확정 실패
- `CANCELING`: PG 취소 처리 중
- `CANCELED`: 결제 취소 완료
- `CONFIRM_FAILED`: PG 승인 실패
- `CANCEL_FAILED`: PG 취소 실패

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
CONFIRM_FAILED
FULFILLMENT_FAILED
CANCEL_FAILED
```

현재는 실패 이력을 저장하고, 취소 실패 건은 `CANCEL_FAILED` 상태로 남깁니다. 자동 재처리는 보류했고,
운영 정책이 정해지면 `CANCEL_FAILED` 재처리 스케줄러를 후속으로 검토합니다.

## Reservation Status During Payment

결제 중 예약 상태 의미:

- `HOLD`: 좌석을 임시 선점했고 결제 가능 시간이 남아 있음
- `PAYMENT_PENDING`: PG 승인 처리 중이라 만료 스케줄러가 건드리면 안 됨
- `RESERVED`: 결제 승인과 좌석 확정 완료
- `EXPIRED`: 선점 시간이 지나 자동 해제됨
- `CANCELED`: 결제 전 취소 또는 보상 취소로 선점 해제됨
- `REFUNDED`: 결제 후 환불 완료
