# 좌석 선택부터 결제·예약 확정까지의 전체 흐름

이 문서는 `event_ticketing_frontend`에서 좌석을 선택한 뒤 `event_ticketing` 백엔드에서 결제와 예약이 최종 확정되기까지의 흐름을 정리한다.

핵심은 다음 네 단계가 서로 다른 상태라는 점이다.

```text
좌석 선택 → 좌석 임시 선점 → PG 결제 승인 → 예약·좌석 최종 확정
```

좌석을 화면에서 선택했다고 좌석을 확보한 것은 아니며, Toss 결제창에서 인증을 마쳤다고 내부 예약까지 확정된 것도 아니다.

## 1. 전체 정상 흐름

```text
이벤트와 회차 선택
  → 회차 좌석 조회
  → 좌석 선택(프론트 로컬 상태)
  → POST /reservations/hold
  → Redis 선점 + DB 좌석 HOLD + 예약 HOLD 생성
  → /checkout/{reservationId}
  → POST /payments/toss/ready
  → Payment READY 생성
  → Toss 결제위젯에서 결제 요청
  → /payments/toss/success?paymentKey&orderId&amount
  → POST /payments/toss/confirm
  → Payment CONFIRMING + Reservation PAYMENT_PENDING
  → Toss 서버 승인
  → Payment APPROVED
  → Reservation RESERVED + ScheduleSeat RESERVED
  → Redis 선점 키 삭제
```

최종 성공 상태는 다음과 같다.

```text
Payment       APPROVED
Reservation   RESERVED
ScheduleSeat  RESERVED
Redis hold key 삭제
```

## 2. 회차 좌석 조회와 화면 선택

프론트는 선택한 회차의 좌석을 조회한다.

```http
GET /event-schedules/{scheduleId}/seats
```

좌석 상태는 다음 의미를 가진다.

| 상태 | 의미 | 화면 선택 가능 여부 |
|---|---|---|
| `AVAILABLE` | 아직 선점되지 않은 좌석 | 가능 |
| `HOLD` | 누군가 결제를 위해 임시 선점한 좌석 | 불가능 |
| `RESERVED` | 결제와 예약이 최종 완료된 좌석 | 불가능 |

프론트의 좌석 클릭은 서버 요청이 아니다. Zustand 좌석 선택 스토어에 아래 값만 저장한다.

```ts
{
  scheduleId,
  scheduleSeatId,
}
```

따라서 이 시점에는 다른 사용자가 같은 좌석을 먼저 선점할 수 있다. 실제 좌석 경쟁은 선점 API에서 결정된다.

좌석 쿼리는 15초 간격으로 다시 조회하고, 브라우저가 다시 포커스를 얻을 때도 갱신한다.

프론트 관련 코드:

- `event_ticketing_frontend/src/features/seats/components/seat-map.tsx`
- `event_ticketing_frontend/src/features/seats/queries.ts`
- `event_ticketing_frontend/src/stores/seat-selection-store.ts`

## 3. 좌석 임시 선점

사용자가 좌석을 고르고 `좌석 선점` 버튼을 누르면 다음 API를 호출한다.

```http
POST /reservations/hold
Authorization: Bearer {accessToken}
Content-Type: application/json

{
  "scheduleId": 1,
  "scheduleSeatId": 100
}
```

성공 응답에는 생성된 예약 ID와 선점 만료 시각이 포함된다.

```json
{
  "id": 25,
  "memberId": 3,
  "scheduleId": 1,
  "scheduleSeatId": 100,
  "status": "HOLD",
  "holdExpiredAt": "2026-07-20T16:05:00"
}
```

프론트는 성공 후 다음 결제 페이지로 이동한다.

```text
/checkout/25
```

프론트 관련 코드:

- `event_ticketing_frontend/src/features/seats/components/seat-map.tsx`
- `event_ticketing_frontend/src/features/reservations/api.ts`
- `event_ticketing_frontend/src/features/reservations/queries.ts`

백엔드 관련 코드:

- `controller/ReservationController.java`
- `user/service/ReservationService.java`
- `core/reservation/Reservation.java`
- `core/scheduleseat/ScheduleSeatRepository.java`

### 3.1 Redis와 DB를 이용한 선점

실제 사용자용 `/reservations/hold` API는 Redis 선점 방식을 사용한다.

처리 순서는 다음과 같다.

```text
1. Redis SET NX로 좌석 선점 키 획득
2. DB ScheduleSeat를 AVAILABLE → HOLD로 조건부 업데이트
3. Reservation을 HOLD 상태로 생성
4. Reservation.holdExpiredAt을 현재 시각 + 5분으로 설정
```

Redis 키 형식:

```text
event-ticketing:schedule:{scheduleId}:schedule-seat:{scheduleSeatId}:hold
```

Redis 연산의 개념은 다음과 같다.

```text
SET holdKey memberId NX EX 300
```

- `NX`: 키가 없을 때만 생성하므로 같은 좌석은 한 요청만 성공한다.
- `EX 300`: 선점 키를 5분 후 만료시킨다.
- 값에는 선점 회원 ID를 저장한다.

Redis 획득 후 DB에도 조건부 업데이트를 실행한다.

```sql
UPDATE schedule_seat
SET status = 'HOLD'
WHERE id = :scheduleSeatId
  AND schedule_id = :scheduleId
  AND status = 'AVAILABLE';
```

변경된 행이 0개면 존재하지 않는 좌석 조합이거나 이미 `HOLD`/`RESERVED`인 좌석이므로 선점에 실패한다.

Redis 키 획득 뒤 DB 업데이트 또는 예약 생성이 실패하면 예외 처리에서 Redis 키를 삭제한다. 실패한 키가 TTL 동안 불필요하게 남는 것을 방지하기 위한 보상 처리다.

SET NX가 `false`로 확정된 좌석은 다른 선점의 키이므로 삭제를 시도하지 않는다(2026-12-07, 패자마다 치르던
Redis 왕복 1회 생략). 응답을 받지 못했거나(예외) 결과가 `null`이면 키가 생겼을 수 있어 자기 토큰으로 삭제를
시도한다. 클라이언트가 재연결 뒤 같은 SET NX를 재전송해 첫 시도가 성공하고 재시도가 `false`를 받는 경우에는
내 키가 TTL까지 남을 수 있다(재현하지 않음). 이때도 DB 좌석은 바뀌지 않아 중복 선점은 없다.

트랜잭션 경계는 SET NX **이후**에 시작한다. 1번(Redis 선점)은 트랜잭션 밖에서 실행하고, 승자만
2~3번(좌석 전이 + 예약 생성)을 하나의 트랜잭션으로 처리한다. 선점 경쟁의 패자가 트랜잭션 진입
비용(DB 커넥션 획득)을 치르지 않게 하기 위해서로, 15,000 동시 요청 측정에서 이 경계가 커넥션 풀
포화를 만드는 것이 실측된 뒤 수정됐다(`docs/seat-hold-benchmark.md` 2부).

회차가 예매 가능한지(활성 회차·이벤트, 시작 시각 전)도 같은 이유로 승자의 트랜잭션 안에서 좌석을 바꾸기
전에 검사한다(2026-12-07). SET NX 앞에 두면 패자도 요청마다 DB 조회를 한 번씩 치른다. 대신 마감·비활성
회차에 몰린 요청 중 SET NX에서 진 요청은 회차 오류가 아니라 `SCHEDULE_SEAT_NOT_AVAILABLE`을 받고, 승자가
잡은 키는 거절과 함께 삭제된다(`docs/seat-hold-benchmark.md` 3부).

### 3.2 같은 좌석에 동시 요청이 들어오면

사용자 A와 B가 같은 좌석을 동시에 선점하는 예시는 다음과 같다.

```text
A: Redis SET NX 성공
B: Redis SET NX 실패 → 좌석 사용 불가 응답

A: DB AVAILABLE → HOLD 조건부 업데이트 성공
A: Reservation HOLD 생성
```

프론트는 선점 충돌 응답을 받으면 해당 회차의 좌석 쿼리를 무효화해 최신 좌석 상태를 다시 가져온다.

Redis 장애와 DB 정합성, 방식별 성능 비교는 별도의 동시성 테스트와 부하 테스트 범위로 본다. 테스트용으로 조건부 업데이트와 비관적 락 선점 API도 `local`/`test` 프로필에서만 존재하며, 사용자 화면은 Redis 선점 API를 호출한다.

## 4. 선점 유효시간과 자동 만료

판매는 회차 시작 시각에 마감된다. 시작 이후에는 좌석 조회·선점·결제 준비가 `EVENT_SCHEDULE_CLOSED`(409)로 거절되며, 환불 마감(`REFUND_NOT_ALLOWED_AFTER_START`)과 같은 기준이다. 이벤트 목록 응답의 `nextStartsAt`은 판매 중(시작 전)인 가장 이른 회차 시각이고, null이면 판매 중 회차가 없는 이벤트다(끝났거나 진행 중만 남음).

선점 시간은 Redis와 예약 모두 5분이다. 결제 준비에 처음 들어가면 둘 다 5분이 한 번 더해져 최대 10분이 된다(`payment.md` 「선점 연장」).

```text
Redis hold key TTL        5분
Reservation.holdExpiredAt 현재 시각 + 5분
```

선점 키의 값은 선점마다 새로 만든 UUID 소유권 토큰이며, 같은 값을 `reservation.hold_token`에도 저장한다.
키는 좌석당 하나뿐이고 TTL로 먼저 사라질 수 있어, 만료·환불처럼 키가 이미 없는 상태에서 좌석을 풀면 그 직후
다른 사용자가 새 키를 만들 수 있다. 이때 키 이름만으로 지우면 남의 키를 지우므로, 모든 해제 경로(확정·취소·만료·
환불·보상 취소·선점 실패 보상)는 Redis 값이 자기 토큰과 같을 때만 지운다. GET과 DEL은 Lua 스크립트로 원자 실행한다.
토큰이 null인 예약(Redis를 거치지 않는 비교용 선점, 토큰 도입 이전 예약)은 삭제를 건너뛰고 TTL에 맡긴다.

두 값의 역할은 다르다.

| 기준 | 역할 |
|---|---|
| Redis TTL | 동시 선점 요청을 빠르게 차단하는 임시 소유권 |
| `holdExpiredAt` | 예약 만료 여부를 판단하는 영속적인 기준 |

Redis 키가 TTL로 사라지는 것만으로 DB 좌석이 `AVAILABLE`로 바뀌지는 않는다. 백엔드의 `ReservationExpireScheduler`가 30초마다 만료된 `HOLD` 예약을 정리한다.

```text
Reservation HOLD → EXPIRED
ScheduleSeat HOLD → AVAILABLE
연결된 Payment READY → CANCELED
Redis hold key 삭제
```

스케줄러는 한 배치에 100개, 한 번 실행할 때 최대 10배치를 처리한다. 따라서 한 번에 최대 1,000건을 정리한다.

스케줄러 주기 때문에 실제 좌석 해제는 `holdExpiredAt`보다 최대 약 30초 늦을 수 있다. 다만 결제 준비와 승인 시작 시에도 만료 시각을 검증하므로 만료된 예약을 정상 결제할 수는 없다.

관련 코드:

- `core/reservation/ReservationExpireScheduler.java`
- `core/reservation/ReservationRepository.java`

### Redis와 DB가 어긋나면

선점 상태가 Redis 키와 DB 예약 두 곳에 있으므로 둘이 어긋나는 경우가 생길 수 있다. 방향은 두 가지고, 복구 경로가 서로 다르다.

| 불일치 | 생기는 경우 | 복구 경로 |
|---|---|---|
| DB는 `HOLD`인데 Redis 키가 없음 | Redis 재시작·키 유실, TTL이 `holdExpiredAt`보다 먼저 지남 | 다른 사용자가 SET NX에 성공해도 `holdIfAvailable` 조건부 업데이트가 0건이라 실패하고, 예외 처리에서 자기 키를 지운다. 중복 선점도 키 누수도 없다 |
| Redis 키만 있고 DB 예약이 없음 | SET NX 직후 DB 트랜잭션 전에 프로세스가 죽음, DB 실패 뒤 예외 처리의 키 삭제까지 실패 | TTL(5분)만이 복구 경로다. 만료 스케줄러는 DB `HOLD`만 순회하므로 이 키를 보지 않는다 |

예약 확정 커밋 뒤 `ReservationHoldKeyManager`의 키 삭제가 실패하는 경우도 있지만, 이때 좌석은 이미 `RESERVED`라 남은 키가 다른 선점을 막는 것 외에 영향이 없고 역시 TTL로 사라진다.

능동적으로 두 저장소를 비교해 맞추는 보정 배치는 없다. DB가 진실의 원천이고 Redis는 TTL이 붙은 빠른 1차 게이트라는 역할 분리 위에서, 첫 방향은 DB 조건부 업데이트가 무해하게 만들고 둘째 방향은 최대 5분(결제 준비로 연장된 선점은 최대 10분) 좌석 차단을 비용으로 TTL이 푼다. 그 차단이 허용되지 않는 요구가 생기면 그때 Redis 키를 스캔해 DB와 대조하는 보정을 붙인다.

두 방향 모두 실제 Redis·MariaDB에서 불일치를 인위로 만들어 확인했다. 절차와 결과는 `docs/manual-verification.md`의 "예약·좌석" 항목에 있다.

## 5. 결제 준비

checkout 페이지에서 사용자가 `결제 준비` 버튼을 누르면 다음 API를 호출한다.

```http
POST /payments/toss/ready
Authorization: Bearer {accessToken}
Content-Type: application/json

{
  "reservationId": 25
}
```

백엔드는 다음 내용을 검증한다.

```text
1. 현재 회원의 예약인지 확인
2. Reservation 상태가 HOLD인지 확인
3. holdExpiredAt이 지나지 않았는지 확인
4. 같은 예약에 진행 중인 결제가 없는지 확인
5. ScheduleSeat에서 결제 금액 조회
6. Payment READY 생성
```

결제 금액은 프론트 요청으로 받지 않고 서버의 `ScheduleSeat.price`를 사용한다. 사용자가 브라우저에서 금액을 변경해 결제 주문을 만드는 것을 막기 위한 구조다.

진행 중인 결제로 판단하는 상태:

```text
READY
CONFIRMING
APPROVED
CANCELING
CANCEL_FAILED
```

결제 준비 응답 예시:

```json
{
  "paymentId": 11,
  "reservationId": 25,
  "orderId": "reservation-25-uuid",
  "amount": 150000,
  "status": "READY",
  "clientKey": "test_gck_...",
  "orderName": "Reservation 25",
  "successUrl": "http://localhost:3001/payments/toss/success",
  "failUrl": "http://localhost:3001/payments/toss/fail"
}
```

이 시점의 상태:

| 대상 | 상태 |
|---|---|
| `ScheduleSeat` | `HOLD` |
| `Reservation` | `HOLD` |
| `Payment` | `READY` |

`ready`는 결제 주문 정보를 만드는 단계일 뿐, 예약을 `PAYMENT_PENDING`으로 변경하지 않는다.

관련 코드:

- `event_ticketing_frontend/src/app/(protected)/checkout/[reservationId]/checkout-client.tsx`
- `event_ticketing_frontend/src/features/payments/api.ts`
- `controller/PaymentController.java`
- `user/service/PaymentService.java`

## 6. Toss 결제위젯 요청

프론트는 ready 응답의 client key로 Toss SDK를 로드하고 결제위젯을 만든다.

```ts
const tossPayments = await loadTossPayments(readyPayment.clientKey);
const widgets = tossPayments.widgets({ customerKey: ANONYMOUS });

await widgets.setAmount({
  currency: "KRW",
  value: readyPayment.amount,
});
```

사용자가 `Toss 결제하기`를 누르면 다음 값으로 결제를 요청한다.

```ts
await widgets.requestPayment({
  orderId: readyPayment.orderId,
  orderName: readyPayment.orderName,
  successUrl,
  failUrl,
  windowTarget: "self",
});
```

Toss 결제 인증이 성공하면 브라우저가 다음 형식의 주소로 이동한다.

```text
/payments/toss/success?paymentKey=...&orderId=...&amount=150000
```

여기까지는 Toss 결제 인증이 끝난 상태다. 내부 서버의 최종 승인과 예약 확정은 아직 끝나지 않았다.

## 7. 결제 승인 요청

Toss 성공 페이지는 URL의 `paymentKey`, `orderId`, `amount`를 읽어 승인 API를 한 번 호출한다.

```http
POST /payments/toss/confirm
Authorization: Bearer {accessToken}
Content-Type: application/json

{
  "paymentKey": "...",
  "orderId": "reservation-25-uuid",
  "amount": 150000
}
```

프론트는 `requestedRef`를 이용해 같은 success 화면에서 effect가 다시 실행되더라도 confirm 요청이 중복 실행되지 않게 한다.

관련 코드:

- `event_ticketing_frontend/src/app/(protected)/payments/toss/success/success-client.tsx`
- `event_ticketing_frontend/src/features/payments/api.ts`

## 8. 승인 시작과 PAYMENT_PENDING

백엔드는 Toss 서버를 호출하기 전에 `REQUIRES_NEW` 트랜잭션에서 승인 시작 상태를 저장한다.

```text
Payment READY → CONFIRMING
Reservation HOLD → PAYMENT_PENDING
```

이 단계에서 확인하는 내용:

```text
orderId가 현재 회원의 Payment인지
요청 amount와 Payment.amount가 같은지
Payment가 READY인지
Reservation이 HOLD인지
Reservation의 선점 시간이 남아 있는지
```

`PAYMENT_PENDING`의 주된 역할은 PG 승인 처리 중인 예약을 만료 스케줄러로부터 보호하는 것이다.

```text
HOLD
  → 만료 스케줄러가 EXPIRED로 변경할 수 있음

PAYMENT_PENDING
  → 결제 승인 처리 중이므로 만료 스케줄러 대상이 아님
```

승인 요청을 시작한 직후 5분이 지나더라도 PG 처리 도중 좌석이 풀리는 경쟁 상황을 방지한다.
`PAYMENT_PENDING`으로 전환할 때 이미 `HOLD` 상태와 만료 시각을 검증했으므로, 이후 예약 확정에서는
`holdExpiredAt`을 다시 검사하지 않는다. 사용자가 유효시간 안에 결제를 시작했다면 Toss 승인 왕복 중
선점 시각이 지나더라도 `RESERVED`로 확정한다.

관련 코드:

- `core/payment/PaymentTransactionService.java`
- `core/reservation/Reservation.java`

## 9. Toss 서버 승인과 Payment APPROVED

승인 시작 상태를 저장한 다음 외부 트랜잭션에서 Toss 서버로 confirm 요청을 보낸다.

```text
paymentGateway.confirm(paymentKey, orderId, amount)
```

외부 PG 호출을 DB 트랜잭션 밖에 둔 이유는 네트워크 응답을 기다리는 동안 DB 트랜잭션과 락을 오래 점유하지 않기 위해서다.

Toss 응답을 받으면 요청값과 다음 항목이 같은지 다시 확인한다.

```text
paymentKey
orderId
amount
```

모두 일치하면 별도 트랜잭션에서 상태를 변경한다.

```text
Payment CONFIRMING → APPROVED
```

결제 수단, 카드사 코드, 마스킹 카드번호, 할부 개월, 영수증 URL, 승인 시각 등의 결제 결과도 Payment에 스냅샷으로 저장한다.

관련 코드:

- `user/service/PaymentService.java`
- `core/payment/PaymentTransactionService.java`
- `core/payment/Payment.java`
- `core/payment/gateway/PaymentGateway.java`
- `core/payment/client/TossPaymentClient.java`

## 10. 예약과 좌석 최종 확정

Toss 승인이 성공한 후 내부 예약 이행을 마무리한다.

```text
Reservation PAYMENT_PENDING → RESERVED
ScheduleSeat HOLD → RESERVED
Redis hold key 삭제
```

예약과 좌석 확정은 같은 트랜잭션에서 처리한다. 좌석 조회에는 비관적 쓰기 락을 사용해 확정·환불·만료 같은 상태 변경과 충돌하지 않게 한다.

관련 코드:

- `core/payment/PaymentReservationFinalizer.java`의 `finalizeApprovedPayment`
- `user/service/ReservationService.java`의 `completePaidReservation`

## 11. 상태 전이 요약

### 정상 흐름

```text
ScheduleSeat
AVAILABLE → HOLD → RESERVED

Reservation
없음 → HOLD → PAYMENT_PENDING → RESERVED

Payment
없음 → READY → CONFIRMING → APPROVED
```

| 시점 | `ScheduleSeat` | `Reservation` | `Payment` |
|---|---|---|---|
| 좌석 조회 | `AVAILABLE` | 없음 | 없음 |
| 좌석 선점 성공 | `HOLD` | `HOLD` | 없음 |
| 결제 준비 | `HOLD` | `HOLD` | `READY` |
| 승인 요청 시작 | `HOLD` | `PAYMENT_PENDING` | `CONFIRMING` |
| PG 승인 저장 | `HOLD` | `PAYMENT_PENDING` | `APPROVED` |
| 예약 최종 확정 | `RESERVED` | `RESERVED` | `APPROVED` |

## 12. 주요 실패 흐름

### 12.1 결제 전 선점 만료

```text
Reservation HOLD → EXPIRED
ScheduleSeat HOLD → AVAILABLE
Payment READY → CANCELED
Redis hold key 삭제
```

### 12.2 사용자의 결제 전 예약 취소

결제 승인 요청 전 `HOLD` 예약만 취소하는 API다. `PAYMENT_PENDING`은 PG 승인 결과가 아직
불명확할 수 있으므로 일반 예약 취소 API에서 409로 거절한다.

```http
PATCH /reservations/{reservationId}/cancel
```

일반적인 결제 전 취소 결과:

```text
Reservation HOLD → CANCELED
ScheduleSeat HOLD → AVAILABLE
Payment READY → CANCELED
Redis hold key 삭제
```

`PAYMENT_PENDING`은 결제 복구가 상태를 먼저 종결하도록 두고, 결제 완료된 `RESERVED` 예약은 이
API로 취소하지 않고 환불 API를 사용한다. 예약 확정 실패에 따른 내부 보상 취소만 별도 도메인 전이로
`PAYMENT_PENDING` 예약과 좌석을 정리할 수 있다.

### 12.3 Toss 승인 실패가 명확한 경우

Toss 조회 결과가 실패, 취소, 만료 또는 존재하지 않음으로 확인되면 다음 상태로 정리한다.

```text
Payment CONFIRMING → CONFIRM_FAILED
Reservation PAYMENT_PENDING → HOLD
```

예약 선점 시간이 남아 있다면 결제를 다시 시도할 수 있다. 이미 시간이 지났다면 이후 만료 스케줄러가 `EXPIRED`로 처리한다.

### 12.4 Toss 승인 결과가 불명확한 경우

승인 요청 중 네트워크가 끊기면 다음 두 상황을 즉시 구분할 수 없다.

```text
Toss도 승인하지 못함
Toss는 승인했지만 우리 서버가 응답을 받지 못함
```

따라서 서버는 Toss 결제 조회 API로 실제 결과를 확인한다.

```text
조회 결과 승인 완료
  → Payment APPROVED
  → 예약·좌석 확정

조회 결과 실패/취소/만료
  → Payment CONFIRM_FAILED
  → Reservation HOLD 복원

조회도 실패하거나 결과 불명확
  → Payment CONFIRMING 유지
  → 복구 스케줄러가 이후 재확인
```

### 12.5 Toss 승인은 성공했지만 예약 확정 실패

결제 승인 후 내부 예약 확정 과정에서 DB 락 타임아웃, 데드락, Redis 삭제 실패 등이 발생할 수 있다.

일시적인 DB 오류는 최대 3회 짧게 재시도한다. **그래도 실패하면 원인에 따라 처리가 갈린다.**
이미 과금된 결제를 되돌리는 일이라 되돌릴 필요가 없는 경우까지 취소하지 않는다.

일시적 오류(`TransientDataAccessException`)는 몇 초 뒤면 해소되는 경우가 많으므로 보상 취소하지 않고
자동 복구에 맡긴다.

```text
Payment APPROVED (유지) + Reservation PAYMENT_PENDING (유지)
  → 실패 이력만 기록
  → recoverStuckApprovals 백오프 재시도 (1~15분)
  → Reservation RESERVED + ScheduleSeat RESERVED
```

이때 confirm 은 `202 ACCEPTED`를 반환한다. 결제는 승인됐고 예약 확정만 진행 중이라는 뜻이다.
클라이언트는 `GET /reservations/{reservationId}`를 폴링해 `RESERVED` 전환을 확인한다.
재시도 상한(5회)을 넘기면 `manualReviewRequired`로 사람 개입 대상이 되며, 자동 환불하지 않는다.

재시도해도 달라지지 않는 영구 비즈니스 오류는 결제만 성공한 상태를 방치하지 않고 보상 취소한다.

```text
Payment APPROVED
  → CANCELING (cancellationType = FULFILLMENT_COMPENSATION)
  → Toss 결제 취소
  → Payment CANCELED
  → Reservation CANCELED
  → ScheduleSeat AVAILABLE
```

Toss 취소까지 실패하면 `CANCEL_FAILED`와 실패 이력을 남겨 수동 운영 확인 대상으로 둔다.

상세한 결제 실패 및 복구 정책은 다음 문서를 참고한다.

- `docs/payment.md`
- `docs/payment-cancellation-recovery.md`

## 13. 결제 완료 후 환불

예약이 이미 `RESERVED`라면 예약 취소가 아니라 환불을 수행한다.

```http
POST /payments/toss/refund
Authorization: Bearer {accessToken}
Content-Type: application/json

{
  "reservationId": 25
}
```

정상 흐름:

```text
Payment APPROVED → CANCELING
Toss 결제 취소 요청
Payment CANCELING → CANCELED
Reservation RESERVED → REFUNDED
ScheduleSeat RESERVED → AVAILABLE
```

환불 정책의 핵심은 Toss 취소가 성공하기 전까지 좌석을 풀지 않는 것이다.

```text
PG 취소 성공
  → 돈이 반환된 것이 확인됨
  → 예약 REFUNDED와 좌석 AVAILABLE 처리

PG 취소 실패
  → 예약과 좌석 유지
  → CANCEL_FAILED 및 실패 이력 기록
```

돈을 돌려주지 못한 상태에서 좌석부터 다른 사용자에게 판매되는 것을 막기 위한 순서다.

환불 가능 기한은 회차 시작 시각까지다. 시작 시각 이후의 환불 요청은 `409`로 거절되고 결제·예약·좌석은 그대로 남는다.
프론트는 시작된 회차의 결제 카드에서 환불 버튼 대신 "공연 시작 후 환불 불가" 안내를 보여 준다.
시작 전에 시작된 환불의 재요청은 계속 처리된다. 관리자 수동 환불은 이 기한을 따르지 않는다.

## 14. 현재 프론트 구현에서 기억할 점

### 선점 타이머 노출

좌석맵 컴포넌트에는 `holdExpiredAt`을 이용한 남은 시간 계산이 있지만 선점 성공 직후 checkout 페이지로 이동한다. 따라서 좌석맵의 선점 완료 메시지와 타이머는 실제 사용자에게 거의 보이지 않는다.

현재 checkout 화면은 예약 상세를 다시 조회하지 않으므로 `holdExpiredAt`과 남은 결제 시간을 표시하지 않는다. 사용자가 checkout에서 오래 머무르면 ready 또는 confirm 호출 시 만료 오류를 받게 된다.

### 결제 준비 중복 요청

같은 예약에 `READY` Payment가 있으면 백엔드는 기존 `paymentId`, `orderId`, 금액을 그대로 반환한다.
이미 `CONFIRMING` 이상으로 진행된 결제가 있거나 기존 `READY`의 금액·회원·PG가 현재 checkout과
다르면 새 ready 요청을 거절한다.

### success 이후 쿼리 갱신

confirm mutation 자체에는 내 예약, 내 결제, 좌석 쿼리를 무효화하는 처리가 없다. 성공 화면에서 새 페이지로 이동하면 해당 화면이 데이터를 조회하지만, 이미 캐시된 데이터를 즉시 동기화하는 관점에서는 보강 여지가 있다.

### 인증 복구

Toss 결제창에서 success URL로 돌아온 뒤에도 confirm은 인증 API다. access token은 메모리 상태이므로 페이지 전환·새로고침 상황에서 refresh token 쿠키를 이용한 access token 재발급이 먼저 정상적으로 끝나야 한다.

## 15. 구현을 다시 볼 때의 체크리스트

```text
[ ] 좌석 클릭은 선택일 뿐 선점이 아니라는 점
[ ] 선점은 Redis SET NX와 DB 조건부 업데이트를 모두 통과해야 한다는 점
[ ] Redis TTL과 Reservation.holdExpiredAt의 역할이 다르다는 점
[ ] Redis-DB 불일치는 두 방향이고, 한쪽은 DB 조건부 업데이트가 막고 다른 쪽은 TTL만이 푼다는 점
[ ] ready는 Payment만 만들며 Reservation은 아직 HOLD라는 점
[ ] confirm 시작 시 PAYMENT_PENDING으로 바꿔 만료 스케줄러를 막는다는 점
[ ] PG 승인과 내부 예약 확정이 별도 단계라는 점
[ ] 최종 성공은 Payment APPROVED + Reservation/Seat RESERVED라는 점
[ ] PG 승인 후 내부 확정 실패는 일시적 오류면 자동 복구, 영구 오류면 보상 취소로 갈린다는 점
[ ] confirm 200은 확정 완료, 202는 확정 진행 중이라는 점
[ ] 결제 전 취소와 결제 후 환불 API가 다르다는 점
[ ] 환불 성공 전에는 좌석을 풀지 않는다는 점
```

한 줄로 요약하면 다음과 같다.

```text
선택은 프론트 상태이고, 선점은 Redis·DB·HOLD 예약이며,
confirm 시작은 PAYMENT_PENDING, Toss 승인은 APPROVED,
예약과 좌석을 RESERVED로 바꿔야 최종 예약 완료다.
```
