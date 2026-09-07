# 결제 승인·취소·복구 재설계 (Design)

> 상태: 설계 합의용 초안. 일부만 구현됨. 현재 구현 흐름은 `docs/payment.md` 참고.
>
> 2026-09-07: 이 문서의 `FULFILLMENT_FAILED` 결제 상태와 `COMPENSATION_PENDING` 예약 상태는 현재 코드에 없다.
> 확정 실패 보상은 APPROVED에서 CANCELING(`FULFILLMENT_COMPENSATION`)으로 한 트랜잭션에 전환한다. 아래 내용은 설계 기록이다.

이 문서는 결제 승인 이후 로컬 예약 확정, 사용자 환불, 확정 실패 보상 취소와 그 복구를 함께 재설계한다.

핵심 목표는 다음과 같다.

- PG 처리 결과가 불명확하거나 돈이 결제된 동안 좌석이 다시 판매되지 않게 한다.
- 사용자 환불과 확정 실패 보상 취소를 구분해 올바른 예약 상태로 마무리한다.
- 프로세스가 어느 트랜잭션 사이에서 종료돼도 DB 상태만으로 복구 대상을 찾을 수 있게 한다.
- 외부 PG 호출 중 DB 락과 커넥션을 점유하지 않는다.

## 1. 현재 구조의 결함

### 1.1 `CANCELING`의 의미가 두 가지다

```text
사용자 환불 : Payment APPROVED, Reservation RESERVED
보상 취소   : PG 승인은 성공했지만 예약 확정 실패, Reservation HOLD
```

현재 복구는 모든 `CANCELING`에 `finalizeRefund()`를 호출한다. 보상 취소 건의 예약은 `HOLD`이므로 `refund()`의 `RESERVED` 검증을 통과하지 못하고 매 실행마다 실패한다.

### 1.2 보상 취소 실패 시 과금된 좌석이 다시 판매된다

현재 보상 취소는 결제 상태만 변경하고 예약과 좌석은 `HOLD`로 둔다. PG 취소 실패 또는 프로세스 종료 후 예약 만료 스케줄러가 `HOLD`를 `EXPIRED`로 변경하면 좌석은 다시 `AVAILABLE`이 된다.

결과적으로 원 사용자는 과금됐지만 예약을 받지 못하고, 해당 좌석은 다른 사용자에게 판매될 수 있다.

### 1.3 PG 승인과 로컬 확정 사이에 두 개의 크래시 구간이 있다

```text
Gap A1
Payment CONFIRMING 저장
→ PG 승인 성공
→ markApproved 전 프로세스 종료
→ DB: CONFIRMING + Reservation HOLD, PG: 승인 완료

Gap A2
Payment APPROVED 저장
→ 예약/좌석 확정 전 프로세스 종료
→ DB: APPROVED + Reservation HOLD, PG: 승인 완료
```

두 경우 모두 기존 예약 만료 스케줄러가 좌석을 풀 수 있다. `cancellationType`은 취소 진입 시에만 기록되므로 이 구간을 잡지 못한다.

### 1.4 `CANCEL_FAILED`는 현재 막다른 상태다

실패 이력만 저장하고 자동 복구하지 않는다. 사용자 환불과 보상 취소 모두 돈 문제가 해결되지 않은 채 남을 수 있다.

## 2. 설계 원칙

1. PG 승인 결과가 불명확하거나 승인 완료가 확인된 동안 예약을 자동 만료하지 않는다.
2. PG 취소 완료가 확인되기 전에는 관련 좌석을 열지 않는다.
3. `CANCEL_FAILED`는 종료 상태가 아니라 복구 대기 상태다.
4. 취소 목적에 따라 사용자 환불과 보상 취소의 로컬 마무리를 분리한다.
5. 외부 PG 호출 전후의 DB 변경은 각각 짧은 트랜잭션으로 처리한다.
6. 복구 대상은 결제 상태로 찾고, 작업자는 DB에서 원자적으로 선점한다.
7. 결제·예약·좌석 DB 상태를 정합성의 기준으로 삼는다. Redis 처리는 멱등한 후속 작업으로 본다.
8. 자동 재시도는 PG 상태 조회 또는 멱등 요청이 준비된 뒤 활성화한다.

## 3. 상태와 필드 변경

### 3.1 취소 목적

`Payment`에 취소 목적을 저장한다.

```text
enum PaymentCancellationType {
    USER_REFUND,
    FULFILLMENT_COMPENSATION
}
```

불변 조건:

- `CANCELING`, `CANCEL_FAILED` 결제는 반드시 `cancellationType`을 가진다.
- 재시도 과정에서 `cancellationType`은 변경하지 않는다.
- 사용자 환불은 `USER_REFUND`, 예약 확정 실패 보상은 `FULFILLMENT_COMPENSATION`만 사용한다.

### 3.2 예약 보호 상태

```text
ReservationStatus.PAYMENT_PENDING
ReservationStatus.COMPENSATION_PENDING
```

- `PAYMENT_PENDING`: PG 승인 요청 또는 승인 결과 복구 중이다.
- `COMPENSATION_PENDING`: 돈은 승인됐지만 예약 확정에 실패해 보상 취소 중이다.
- 두 상태는 예약 만료 대상이 아니다.

좌석은 우선 기존 `HOLD`를 유지한다. 좌석 선점 쿼리는 `AVAILABLE`만 획득하므로 기능적으로 재판매가 차단된다.

`ScheduleSeatStatus.BLOCKED`는 모니터링에서 일반 선점과 장애 차단을 구분할 필요가 생길 때 후속 도입한다.

### 3.3 PG 조회에 필요한 식별자

승인 요청에 사용한 `paymentKey`를 PG 호출 전에 `Payment`에 저장한다. 그래야 `CONFIRMING` 상태에서 프로세스가 종료돼도 PG 상태를 조회할 수 있다.

### 3.4 복구 제어 필드

복구 상태는 `Payment`에 둔다.

```text
recoveryRetryCount
nextRecoveryAt
recoveryLeaseUntil
manualReviewRequired
```

- `recoveryRetryCount`, `nextRecoveryAt`: 재시도 횟수와 backoff를 관리한다. **(구현됨 — `Payment`에 저장, 복구 3개 루프에 적용)**
- `recoveryLeaseUntil`: 스케줄러와 수동 복구의 중복 PG 호출을 막는 작업 임대 시간이다. **(후속 단계 — 9장·16장. 현재 단계는 조건부 상태 전이 선점으로 대체)**
- `manualReviewRequired`: 자동 재시도 한도 초과 또는 자동 판단 불가 상태를 표시한다. **(구현됨 — 상한 초과 시 CONFIRMING/APPROVED에 세팅해 자동 대상에서 제외. CANCELING은 CANCEL_FAILED로 이탈. 플래그 해제 운영 API는 후속)**

`PaymentFailure`는 작업 큐로 쓰지 않고 append-only 감사 이력으로 유지한다. 한 번의 실패마다 원인과 당시 상태를 기록하며, 재시도 횟수의 기준 데이터로 사용하지 않는다.

## 4. 승인 흐름

### 4.1 승인 시작

PG 호출 전 단일 DB 트랜잭션에서 처리한다.

```text
Payment      READY -> CONFIRMING
Payment      요청 paymentKey 저장
Reservation  HOLD  -> PAYMENT_PENDING
ScheduleSeat HOLD 유지
```

트랜잭션 커밋 후 PG 승인을 호출한다. `PAYMENT_PENDING`은 만료 스케줄러가 처리하지 않으므로 PG 호출 중 좌석이 풀리지 않는다.

`startConfirm`은 현재도 예약을 조회·락(`findByIdAndMemberIdForUpdate` + `validatePayable`)하므로, `PAYMENT_PENDING` 전환은 추가 조회나 트랜잭션 없이 같은 트랜잭션에 예약 UPDATE 한 번을 더하는 비용이다.

### 4.2 PG 승인 성공

PG 응답의 `paymentKey`, `orderId`, `amount`를 검증한 뒤 단일 DB 트랜잭션으로 로컬 상태를 확정한다.

```text
Payment      CONFIRMING      -> APPROVED
Reservation  PAYMENT_PENDING -> RESERVED
ScheduleSeat HOLD            -> RESERVED
```

커밋 후 Redis 선점 키를 삭제한다. Redis 삭제 실패는 DB 트랜잭션을 되돌릴 수 없으므로 로그를 남기고 멱등 재시도한다. 좌석 판매 가능 여부의 기준은 DB `ScheduleSeat` 상태다.

### 4.3 PG 승인 거절이 확정된 경우

PG가 승인을 명시적으로 거절한 경우 단일 DB 트랜잭션으로 처리한다.

```text
Payment CONFIRMING -> CONFIRM_FAILED

원래 holdExpiredAt이 남아 있으면:
  Reservation PAYMENT_PENDING -> HOLD
  ScheduleSeat HOLD 유지

이미 holdExpiredAt이 지났으면:
  Reservation PAYMENT_PENDING -> EXPIRED
  ScheduleSeat HOLD -> AVAILABLE
```

네트워크 타임아웃처럼 승인 여부가 불명확한 예외는 `CONFIRM_FAILED`로 단정하지 않는다. `CONFIRMING + PAYMENT_PENDING`을 유지하고 복구 워크리스트로 넘긴다.

### 4.4 PG 승인 확인 후 로컬 확정 실패

신규 흐름에서는 결제 `APPROVED`와 예약 `RESERVED`를 같은 트랜잭션으로 저장한다. 따라서 로컬 확정 트랜잭션이 실패하면 DB는 `CONFIRMING + PAYMENT_PENDING`에 머물고, PG에만 승인이 반영된 상태가 된다.

일시적인 DB 예외는 제한된 횟수만큼 로컬 확정을 재시도한다. PG 승인은 확인됐지만 데이터 불일치 등으로 로컬 확정이 불가능하면 먼저 좌석을 보호한 상태로 보상 취소 대기로 전환한다.

단일 DB 트랜잭션:

```text
Payment      CONFIRMING      -> FULFILLMENT_FAILED
Reservation  PAYMENT_PENDING -> COMPENSATION_PENDING
ScheduleSeat HOLD 유지
PaymentFailure에 FULFILLMENT_FAILED 감사 이력 추가
```

그다음 별도 DB 트랜잭션에서 보상 취소 작업을 시작한다.

```text
Payment FULFILLMENT_FAILED -> CANCELING
cancellationType = FULFILLMENT_COMPENSATION
```

첫 번째 트랜잭션 이후 프로세스가 종료돼도 예약은 `COMPENSATION_PENDING`이라 좌석이 만료되지 않는다. `FULFILLMENT_FAILED` 워크리스트가 취소 시작을 이어간다.

### 4.5 PG 승인 후 로컬 응답 검증 실패

PG HTTP 호출은 성공했지만 응답의 `paymentKey`/`orderId`/`amount`가 요청과 일치하지 않는 경우다. **PG 호출 실패와 PG 승인 후 검증 실패는 서로 다른 장애다.** 응답 DTO 매핑 오류로 최초 응답만 잘못 읽었을 수 있으므로 검증 실패를 곧바로 보상 취소로 단정하지 않는다. 동시에, 이미 PG 과금이 끝났을 수 있으므로 절대 `CONFIRM_FAILED`(예약 복원, 환불 없음)로도 처리하지 않는다.

```text
검증 불일치:
  Payment      CONFIRMING 유지            (CONFIRM_FAILED로 바꾸지 않음)
  Reservation  PAYMENT_PENDING 유지
  -> PG 상태 조회로 진실을 확인

조회 결과 분기:
  요청과 정상 일치              -> 로컬 승인 확정 재시도 (4.2)
  PG는 승인됐지만 금액/orderId 불일치 -> 예약 확정 금지, FULFILLMENT_COMPENSATION 보상 취소
  조회도 불명확                -> 상태 유지, 수동 검토 또는 재조회
```

이 분기는 PG 상태 조회(10장)에 의존하므로, 조회 기능이 준비되기 전에는 활성화할 수 없다(14장 순서). CONFIRMING에 머문 이 건은 8.1 워크리스트가 동일 분기로 이어받는다.

## 5. 사용자 환불

### 5.1 환불 시작

```text
출발: Payment APPROVED, Reservation RESERVED, ScheduleSeat RESERVED
```

단일 DB 트랜잭션:

```text
Payment APPROVED -> CANCELING
cancellationType = USER_REFUND
```

예약과 좌석은 PG 취소 확인 전까지 `RESERVED`로 유지한다.

### 5.2 PG 취소 성공

단일 DB 트랜잭션:

```text
Payment      CANCELING -> CANCELED
Reservation  RESERVED  -> REFUNDED
ScheduleSeat RESERVED  -> AVAILABLE
```

커밋 후 Redis 키 삭제를 멱등하게 시도한다. 현재 `finalizeRefund()`의 DB 원자적 처리 방향을 유지한다.

### 5.3 PG 취소 실패 또는 결과 불명확

- PG가 취소 실패를 명시하면 `CANCEL_FAILED`로 변경한다.
- 타임아웃처럼 결과가 불명확하면 `CANCELING`을 유지한다.
- 두 경우 모두 예약과 좌석은 `RESERVED`로 유지한다.

## 6. 확정 실패 보상 취소

### 6.1 취소 시작

```text
출발: Payment FULFILLMENT_FAILED
      Reservation COMPENSATION_PENDING
      ScheduleSeat HOLD
```

단일 DB 트랜잭션:

```text
Payment FULFILLMENT_FAILED -> CANCELING
cancellationType = FULFILLMENT_COMPENSATION
```

### 6.2 PG 취소 성공

단일 DB 트랜잭션:

```text
Payment      CANCELING            -> CANCELED
Reservation  COMPENSATION_PENDING -> CANCELED
ScheduleSeat HOLD                 -> AVAILABLE
```

커밋 후 Redis 선점 키 삭제를 멱등하게 시도한다.

### 6.3 PG 취소 실패 또는 결과 불명확

```text
명시적 실패:
  Payment CANCELING -> CANCEL_FAILED

결과 불명확:
  Payment CANCELING 유지

공통:
  Reservation COMPENSATION_PENDING 유지
  ScheduleSeat HOLD 유지
```

취소가 확인될 때까지 좌석을 열지 않는다.

## 7. 예약 만료 방어선

### 7.1 기본 방어

신규 흐름은 승인 시작 시 예약을 `PAYMENT_PENDING`으로 변경하고, 보상 취소 시 `COMPENSATION_PENDING`으로 변경한다. 예약 만료 스케줄러는 `HOLD`만 처리하므로 두 상태는 자동으로 제외된다.

### 7.2 레거시·전환기 가드

기존 데이터나 배포 중간 상태에는 `HOLD` 예약이 남을 수 있다. 만료 스케줄러는 예약을 만료하기 전에 다음 결제 상태가 연결돼 있는지 확인하고, 존재하면 만료하지 않는다.

```text
CONFIRMING
APPROVED
FULFILLMENT_FAILED
CANCELING
CANCEL_FAILED
```

가드와 만료 변경은 같은 DB 트랜잭션에서 수행한다. 모든 관련 흐름의 락 순서는 다음으로 통일한다.

```text
Reservation -> Payment -> ScheduleSeat
```

만료 작업이 예약 락을 먼저 획득한 경우 결제 시작은 만료 커밋 후 예약 상태 검증에 실패한다. 결제 시작이 먼저 예약 락을 획득한 경우 만료 작업은 변경된 `PAYMENT_PENDING` 상태를 확인하고 종료한다.

## 8. 상태 기반 복구 워크리스트

복구는 `cancellationType`만 보지 않고 결제 상태와 연결된 예약 상태를 함께 본다.

### 8.1 `CONFIRMING`

PG 상태를 조회한다.

- 승인 완료: 로컬 승인 확정을 재시도한다.
- 승인 거절·미승인 확정: `CONFIRM_FAILED`로 마무리하고 예약을 `HOLD` 또는 `EXPIRED`로 복원한다.
- 조회 불가·결과 불명확: 상태를 유지하고 backoff 후 재시도한다.
- PG 승인은 확인됐지만 로컬 확정이 불가능: `FULFILLMENT_FAILED + COMPENSATION_PENDING`으로 전환한다.
- 최초 응답 검증 실패로 `CONFIRMING`에 머문 건(4.5)도 위 분기로 동일하게 처리한다.

### 8.2 `APPROVED + 예약 미확정`

신규 원자적 승인 마무리에서는 생성되지 않아야 하는 불일치다. 기존 데이터 또는 전환기 방어용으로 처리한다.

- 예약이 `PAYMENT_PENDING`이고 확정 가능하면 예약·좌석 확정을 재시도한다.
- 예약 확정이 불가능하면 `FULFILLMENT_FAILED + COMPENSATION_PENDING`으로 전환한다.
- 레거시 `HOLD`라면 먼저 같은 트랜잭션에서 `COMPENSATION_PENDING`으로 보호한 뒤 보상 취소 정책을 적용한다.

### 8.3 `FULFILLMENT_FAILED`

예약이 `COMPENSATION_PENDING`인지 검증하고 보상 취소를 시작한다.

```text
Payment FULFILLMENT_FAILED -> CANCELING
cancellationType = FULFILLMENT_COMPENSATION
```

### 8.4 `CANCELING`

PG 취소 상태를 조회하거나 동일 멱등 키로 취소를 재호출한다. 성공이 확인되면 `cancellationType`에 따라 분기한다.

```text
USER_REFUND
  Reservation RESERVED -> REFUNDED
  ScheduleSeat RESERVED -> AVAILABLE

FULFILLMENT_COMPENSATION
  Reservation COMPENSATION_PENDING -> CANCELED
  ScheduleSeat HOLD -> AVAILABLE
```

### 8.5 `CANCEL_FAILED`

`nextRecoveryAt`이 지난 건을 원자적으로 선점해 `CANCELING`으로 전환하고 취소를 재시도한다. `cancellationType`은 유지한다.

실패하면:

```text
Payment CANCEL_FAILED 유지
recoveryRetryCount 증가
nextRecoveryAt 갱신
PaymentFailure 감사 이력 추가
예약/좌석 상태 유지
```

자동 재시도 한도를 넘으면 `manualReviewRequired=true`로 설정하고 자동 대상에서 제외한다. 돈 문제는 해결되지 않았으므로 성공 또는 해결 상태로 표시하지 않는다.

## 9. 복구 작업 선점과 동시 실행

조회와 PG 호출 사이에는 DB 트랜잭션을 유지하지 않는다.

**설계안 1단계(단일 인스턴스)**: `CANCEL_FAILED -> CANCELING` 조건부 상태 전이로 작업을 선점한다(한 작업자만 전이에 성공). `CANCELING`은 나이 임계값 이후에만 워크리스트가 다시 집는다. 단, 수동 복구 API와 스케줄러가 동시에 실행되면 같은 `CANCELING`을 함께 조회할 수 있으므로, 그 구간의 중복 PG 호출 안전성은 PG 멱등성(10장)에 의존한다. 즉 **이 설계 단계는 "단일 복구 실행"을 가정한다.**

**후속(실서비스) 단계**: `recoveryLeaseUntil`을 조건부 업데이트해 `CANCELING`/`CONFIRMING`까지 원자적으로 선점한다.

개념적인 선점 조건:

```text
payment.id = :id
AND payment.status = :expectedStatus
AND (recoveryLeaseUntil IS NULL OR recoveryLeaseUntil < now)
```

선점에 성공한 작업자만 PG를 호출한다. 작업 종료 시 lease를 해제하고, 프로세스가 종료되면 lease 만료 후 다른 작업자가 이어받는다.

이 규칙은 자동 스케줄러, 수동 테스트 API, 향후 다중 인스턴스에 동일하게 적용한다.

비관적 락은 짧은 상태 변경 트랜잭션에만 사용하고 PG 호출 중에는 보유하지 않는다.

## 10. PG 상태 조회와 멱등성

자동 복구 활성화 전에 다음 중 하나 이상을 구현해야 한다.

```text
1. GET /v1/payments/{paymentKey}로 현재 승인·취소 상태 조회
2. 결제별로 고정된 Idempotency-Key를 사용한 승인/취소 재호출
3. "이미 승인/취소됨" 응답을 성공 상태로 매핑
```

네트워크 예외는 실패 확정이 아니라 결과 불명확으로 분류한다. HTTP 상태와 Toss 오류 코드를 기준으로 다음을 구분해야 한다.

- 명시적 승인/취소 거절
- 이미 처리된 요청
- 재시도 가능한 일시 장애
- 결과가 불명확한 타임아웃·연결 종료

Mock 게이트웨이로 상태 전이와 복구 분기는 검증할 수 있지만, 실제 자동 재시도는 Toss 연동 검증 전 활성화하지 않는다.

## 11. 트랜잭션 및 정합성 경계

DB에서 원자적으로 묶는 대상:

- 결제 상태
- 예약 상태
- 좌석 상태
- 복구 제어 필드

DB 트랜잭션과 원자적으로 묶이지 않는 대상:

- Toss API 호출
- Redis 키 삭제
- 알림과 메트릭 전송

외부 작업은 멱등하게 재실행할 수 있어야 한다. DB 상태를 기준으로 외부 작업의 필요 여부를 판단한다.

로컬 마무리 메서드는 다음 불변 조건을 검증한다.

- 결제와 예약의 `reservationId`가 일치한다.
- `USER_REFUND`는 `RESERVED` 예약만 `REFUNDED`로 변경한다.
- `FULFILLMENT_COMPENSATION`은 `COMPENSATION_PENDING` 예약만 `CANCELED`로 변경한다.
- 이미 목표 상태라면 성공 no-op으로 처리한다.
- 서로 다른 목표 상태라면 예외로 숨기지 말고 수동 검토 대상으로 격리한다.

## 12. 인덱스

복구 조회를 위해 다음 인덱스를 둔다.

```text
Payment(status, next_recovery_at)
Payment(recovery_lease_until)          // 후속 단계(lease) 도입 시
Payment(reservation_id, status)
Reservation(status, hold_expired_at)   // 이미 존재(idx_reservation_status_hold_expired_at) — 신규 추가가 아니라 유지·실행계획 확인
```

실제 쿼리와 데이터 분포를 기준으로 실행 계획을 확인한다. 작은 데이터에서는 성능보다 조회 조건과 인덱스 순서가 일치하는지를 먼저 검증한다.

## 13. 테스트 전략

### 13.1 상태 전이 단위 테스트

- 승인 시작 시 `CONFIRMING + PAYMENT_PENDING`
- 승인 성공 시 `APPROVED + RESERVED + 좌석 RESERVED`
- 명시적 승인 실패 시 `CONFIRM_FAILED`와 예약 복원/만료
- 사용자 환불과 보상 취소의 `cancellationType` 구분
- 보상 취소 시작 시 `COMPENSATION_PENDING`
- 취소 성공 시 목적별 마무리 상태
- `CANCEL_FAILED` 재시도와 한도 초과

### 13.2 트랜잭션 통합 테스트

- 결제·예약·좌석 중 하나의 변경이 실패하면 전체 DB 변경 롤백
- Redis 삭제 실패가 DB 커밋을 되돌리지 않는지 확인
- 결제와 예약 ID 불일치 거부
- 멱등 재실행 시 동일 결과 유지

### 13.3 크래시 구간 복구 테스트

- `CONFIRMING` 커밋 후 PG 호출 전 종료
- PG 승인 성공 후 로컬 승인 확정 전 종료
- `APPROVED` 레거시 불일치
- `FULFILLMENT_FAILED` 보호 완료 후 취소 시작 전 종료
- PG 취소 성공 후 로컬 마무리 전 종료
- `CANCEL_FAILED` 이후 재시도

### 13.4 동시성 테스트

- 만료 스케줄러와 승인 시작 경쟁
- 자동 복구와 수동 복구의 동일 결제 선점 경쟁
- 두 복구 작업자가 동일 `CANCEL_FAILED`를 조회한 경우 한 작업자만 PG 호출
- lease 보유 작업자 종료 후 lease 만료를 통한 재선점

## 14. 구현 순서

원칙: 신규 원자 승인 흐름은 **PG 상태 조회와 CONFIRMING 복구가 준비된 뒤에만** 활성화한다. `PAYMENT_PENDING`이 좌석 재판매는 막아도, PG 조회가 없으면 CONFIRMING에서 영구 정지하기 때문이다(4.5·8.1도 PG 조회에 의존).

```text
1. PaymentGateway.getPaymentStatus(paymentKey) + Fake/Mock 구현, PG 오류 분류 (10장)
2. CONFIRMING 복구 구현 + 크래시/응답검증실패(4.5) 복구 테스트
3. Reservation PAYMENT_PENDING / COMPENSATION_PENDING 추가
4. Payment cancellationType, PG 조회용 paymentKey 선저장, backoff 필드(recoveryRetryCount, nextRecoveryAt) 추가
5. 승인 시작·로컬 확정을 신규 원자 흐름으로 전환  (1~4 준비 후 기능 플래그로만 활성화)
6. 만료 스케줄러 상태 제외 + 레거시 결제 상태 가드
7. 사용자 환불/보상 취소 마무리 분리 + 불변 조건 검증  (finalizeRefund 락 순서를 R->P->S로 정정)
8. 상태별 복구 워크리스트 (조건부 상태 전이 선점, 단일 복구 실행 가정)
9. 자동 복구 활성화 + backoff/한도
10. (실서비스) lease 선점(recoveryLeaseUntil), manualReviewRequired
11. 운영 알림·메트릭·수동 처리 API
```

각 단계는 단위·통합 테스트를 함께 추가한다. 신규 승인 흐름(5)은 1·2가 검증되기 전에는 활성화하지 않는다. 실 Toss 연동 검증 전에는 로컬·테스트 프로필로만 활성화하거나 CONFIRMING 수동 처리 절차를 명시한다.

## 15. 운영 도구 — 후속 단계

- `PAYMENT_PENDING`, `COMPENSATION_PENDING`, `manualReviewRequired` 장기 체류 메트릭
- 자동 재시도 한도 초과 알림
- 결제 ID 단위 PG 상태 조회와 복구 재실행 API
- PG 취소 확인 후 로컬 상태 마무리
- 수동 환불 확인 후 좌석 해제
- 정책상 허용할 경우 환불 대신 예약·좌석 확정

운영 API는 ADMIN 권한 또는 내부 운영 경계가 준비된 뒤 노출한다. 현재 테스트 API는 로컬·테스트 프로필로 제한한다.

## 16. 결정 사항과 미해결 항목

결정:

- 승인 중 예약 보호를 위해 `PAYMENT_PENDING`을 도입한다.
- 보상 취소 중 예약 보호를 위해 `COMPENSATION_PENDING`을 도입한다.
- 좌석은 우선 `HOLD`를 유지하고 `BLOCKED` 도입은 보류한다.
- `PaymentFailure`는 감사 이력으로 유지하고 복구 제어 상태는 `Payment`에 둔다.
- 자동 재시도보다 PG 상태 조회와 멱등성 검증을 먼저 완료한다.
- PG 승인 후 응답 검증 실패는 `CONFIRM_FAILED`가 아니라 `CONFIRMING` 유지 + PG 조회로 분기한다(재확정/보상취소/수동). (4.5)
- 신규 원자 승인 흐름은 PG 조회·CONFIRMING 복구와 같은 활성화 단위로 묶는다. (14장)
- 복구 제어 필드 중 `recoveryRetryCount`·`nextRecoveryAt`은 현재 단계, `recoveryLeaseUntil`·`manualReviewRequired`는 후속 단계로 둔다. 현재 단계는 조건부 상태 전이 선점 + 단일 복구 실행을 가정한다. (3.4·9장)

추가 결정 필요:

- 자동 재시도 횟수, backoff, lease 시간
- 승인 완료 후 로컬 확정 실패 시 재시도 횟수와 보상 전환 기준
- PG 승인 거절 후 남은 HOLD 시간을 유지할지 즉시 예약을 취소할지
- 스키마 마이그레이션 및 기존 `HOLD`/결제 불일치 데이터 보정 방법
- 수동 검토 후 예약을 살릴 수 있는 정책 범위
