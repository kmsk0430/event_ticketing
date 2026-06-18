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
READY
  -> CONFIRMING
  -> Toss confirm 요청
  -> APPROVED
  -> 예약 확정
```

`CONFIRMING`과 `APPROVED` 저장은 `PaymentTransactionService`에서 별도 트랜잭션으로 처리합니다. Toss 승인 성공 이후 내부 저장이 롤백으로 사라지는 상황을 줄이기 위한 구조입니다.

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
  -> CANCELED
```

예약 확정은 일시적인 DB 오류에 대해 짧게 즉시 재시도합니다. 비즈니스 상태 오류는 재시도하지 않고 실패 처리합니다.

## Cancel Failure

보상 취소까지 실패하면 상태와 실패 이력을 남깁니다.

```text
CANCELING
  -> CANCEL_FAILED
```

`CANCEL_FAILED`는 이후 재처리 스케줄러나 운영 도구가 대상으로 삼을 상태입니다.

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
  -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE   (finishRefund)
```

`confirm`과 동일하게 `refund`는 외부 PG 호출을 트랜잭션 밖에 두고, 상태 변경은 `PaymentTransactionService`의 짧은 별도 트랜잭션으로 처리합니다.

순서 원칙:

```text
환불 성공 전까지 좌석을 풀지 않는다.
Toss 취소가 성공한 뒤에만 예약 REFUNDED + 좌석 AVAILABLE로 전환한다.
Toss 취소가 실패하면 CANCEL_FAILED와 실패 이력을 남기고 좌석/예약은 그대로 둔다. (돈을 돌려주지 못했으면 좌석도 풀지 않는다)
```

상태 검증:

```text
RESERVED가 아닌 예약은 환불할 수 없다. (Only reserved reservation can be refunded.)
APPROVED 결제가 없으면 환불할 수 없다. (Approved payment not found.)
이미 환불된 예약을 다시 환불 요청하면 RESERVED가 아니므로 환불 전에 막힌다. (멱등)
```

남은 한계:

```text
Toss 취소 성공 후 예약 환불 처리(좌석 반환)가 일시적 DB 오류로 끝까지 실패하면,
결제는 CANCELED인데 예약은 RESERVED로 남을 수 있다. (돈은 환불됨, 좌석만 미반환)
짧은 재시도로 대부분 흡수하며, 이 경우는 confirm의 승인-확정 사이 공백과 함께 재처리 대상으로 다룬다.
```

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

현재는 실패 이력을 저장하고, 취소 실패 건은 `CANCEL_FAILED` 상태로 남깁니다. 다음 단계는 `CANCEL_FAILED` 결제를 재처리하는 스케줄러입니다.
