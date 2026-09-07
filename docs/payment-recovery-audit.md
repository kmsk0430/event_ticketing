# 결제 복구 교차 검증 (Audit)

Claude Code와 Codex가 각각 예약·결제·자동 복구 흐름을 검토한 결과를 대조하고, 각 주장을 코드로 확인한 기록이다.

- 검토 시점: 2026-07-30
- 검토 범위: 좌석 선점 → 결제 승인 → 예약 확정 → 보상 취소 → 사용자 환불 → 자동 복구
- 검토 기준 커밋: `payment.confirm` 지표 추가(#19) 병합 직후
- 코드 변경 없음. 리뷰와 검증만 수행했다.
- 2026-09-07 후기: A1의 `FULFILLMENT_FAILED`는 원자적 CANCELING 전환으로 해결된 뒤 상태 자체를 제거했다.
  아래 본문의 `FULFILLMENT_FAILED` 언급은 검토 시점의 기록이다.

`AGENTS.md`의 "두 에이전트의 판단이 갈리면 임의로 한쪽을 택하지 말고 차이를 명시한다"에 따라, 합의된 것과 갈린 것을 나눠 적는다.

## 검증 방법

각 주장을 코드에서 직접 확인했다. 확인하지 못한 것은 그렇게 표시한다.

| 표기 | 의미 |
|---|---|
| 확인됨 | 해당 코드를 읽고 주장이 사실임을 확인했다 |
| 메커니즘 확인 | 코드상 조건은 성립하지만 실제 발생은 재현하지 않았다 |
| 정정 | 주장의 일부가 코드와 다르다 |

인용한 `file:line`은 7차에서 23곳 전수 재확인했다. **6곳이 어긋나 바로잡았다.**
가장 크게 틀린 것은 `Reservation.java`로 18줄 차이가 났다.

원인은 읽는 방식이었다. 토큰을 아끼려고 `grep -v`로 import·빈 줄을 걸러 파일을 읽고, **그 걸러진
출력의 줄 번호를 인용**했다. 필터를 거치면 번호가 원본과 달라진다. 나머지 다섯 곳은 메서드 선언
줄을 적고 실제 문장은 그다음 줄인 off-by-one이었다.

인용 줄 번호는 **필터 없이 읽은 원본 기준으로 적고, 인용 후 그 줄을 다시 출력해 대조한다.**

### 검증 이력

이 문서는 아홉 차례 교차 검증을 거쳤다. 각 라운드에서 상대의 서술을 코드로 다시 확인했다.

| 라운드 | 수행 | 결과 |
|---|---|---|
| 1차 | Claude가 Codex 리뷰 6건을 코드로 검증 | 6건 모두 확인. A1은 Codex 서술보다 심각(운영 조회 API에서도 제외). "기존 TODO에 없던 구멍"이라는 서술은 정정(설계 문서 §4.4에 이미 있음) |
| 2차 | Codex가 Claude 서술 C1·C3을 수정 | C1 정정은 타당. C3은 Claude가 재반박했으나 3차에서 철회 |
| 3차 | Codex가 C3 재반박, Claude가 코드로 재확인 | **Codex가 옳다.** Claude의 "항상 먼저 포기" 단정은 `T1`(승인 커밋)과 `T6`(프론트 타이머 시작)을 같은 시점으로 놓은 계산 오류였다. C1의 프론트 표시 문구도 Codex 지적대로 정정. 검증 과정에서 C6을 새로 발견 |
| 4차 | Claude가 백엔드·프론트를 처음부터 재확인 | 기존 항목은 모두 유지. **A5**(`CANCEL_FAILED` 이후 사용자 출구 차단)를 새로 발견. 문서 자체의 공백 3건(C6 우선순위 누락, MariaDB 테스트 전제 미기재, 완료 정의의 사용자 기준 부재)을 보완 |
| 5차 | Codex가 백엔드·프론트를 재대조, Claude가 코드로 검증 | **F1~F4를 새로 발견.** 4건 모두 확인됨. F1(정상 APPROVED 반복 선택)은 Codex 서술보다 심각(기아 성립 + 지표 오염). F3 심각도만 판단이 갈림(Codex M~H / Claude M) |
| 6차 | Codex가 문서를 정리, Claude가 코드로 검증 | 우선순위 재작성 후 남아 있던 **본문의 낡은 번호 참조 6곳**을 Codex가 정정(모두 새 번호와 일치함을 확인). `CANCELING` 이탈 시 `manualReviewRequired`가 켜지지 않는다는 새 주장도 확인됨(`Payment.exitAutoRecovery`). Claude가 지표·플래그 감지 비대칭을 추가 |
| 7차 | Codex가 문서 의미를 재검토, Claude가 코드·git 으로 검증 | 새 결제 정합성 문제는 없음. **누적 Counter 와 현재 큐를 같은 집합으로 서술한 것**(Codex 지적, 타당)과 **미해결 실패 이력을 큐 진입 조건으로 쓴 것**(Codex 지적, 타당)을 정정. C4·C5·D1이 처음 포함된 커밋을 git 이력으로 확인하되 작성 주체는 단정하지 않음. 인용 `file:line` 23곳을 전수 재확인해 6곳 정정 |
| 8차 | Codex가 7차 정정을 반영, Claude가 미검토 영역을 재확인 | Codex의 "작성 주체는 단정하지 않음" 정정을 **수용**(git author 는 김민섭이므로 저장소만으로 작성 주체를 증명할 수 없다). 7차 인용 5곳 재확인 OK. `ready()`·사용자 취소 경로에서 **G1을 새로 발견** |
| 9차 | Codex가 예약 생성부터 결제·복구·프론트까지 최종 전수 검증 | 기존 A1~G1 유지. **H1**(`ready` 응답 유실 후 재진입 차단), **H2**(불명확 PG 상태의 수동 이탈에 실패 이력 없음)를 새로 발견. 신규 DB 필드의 운영 migration 영향도 구현 범위에 추가 |

아홉 라운드를 거쳐 **미합의 항목은 F3 심각도 하나다.** A5, C6, F1, G1, H1, H2는 아직 실측하지 않았다.

**F1은 4차까지 양측 모두 놓쳤다.** 상태 기계만 보고 "APPROVED = 복구 대상"으로 읽었고, 그것이 정상
완료 상태이기도 하다는 점을 확인하지 않았다. `AGENTS.md`의 "최악의 결과를 쓰기 전에 그것을 막는 다른
방어가 없는지 확인한다"와 짝이 되는 반대 방향의 실수다. **대상을 고르는 조건이 너무 넓지 않은지도
같이 봐야 한다.**

## 요약

| # | 발견 | 제기 | 검증 | 등급 |
|---|---|---|---|---|
| A1 | `FULFILLMENT_FAILED` 자동 복구 공백 | Codex | 확인됨 (더 심각) | H |
| A2 | PG 취소에 고정 멱등키 없음 | Codex | 확인됨 | H |
| A3 | 취소 응답을 검증하지 않음 | Codex | 확인됨 | H |
| A4 | 취소 timeout을 확정 실패로 처리 | Codex | 확인됨 | H |
| A5 | `CANCEL_FAILED` 이후 사용자 출구 차단 | Codex(A4) → Claude 도출 | 확인됨 | H |
| F1 | 정상 완료 `APPROVED`가 매분 복구 대상에 재선택 | Codex | 확인됨 (더 심각) | H |
| F2 | 승인 API 재진입 멱등성 없음 | Codex | 확인됨 | H |
| F3 | 환불 API 재요청 멱등성 없음 | Codex | 확인됨 (심각도 판단 갈림) | M |
| F4 | PG 호출 시간 상한 없음 | Codex | 확인됨 | H |
| G1 | 예약 취소 API가 좌석만 풀고 결제를 두고 감 | Claude | 확인됨 | H |
| H1 | 결제 준비 `ready` 응답 유실 후 재진입 불가 | Codex | 확인됨 | M |
| H2 | 불명확 PG 상태가 수동 개입으로 이탈해도 실패 이력 없음 | Codex | 확인됨 | M |
| B1 | 복구 작업 claim 없음 | 양측 | 확인됨 | H |
| B2 | 복구 API 권한 없음 + 타인 결제 정보 노출 | 양측 | 확인됨 | H |
| B3 | `minAgeSeconds` 음수 미검증 | 양측 | 확인됨 | M |
| C1 | 락 획득 순서 역전 (데드락 가능) | Claude | 메커니즘 확인 | H |
| C2 | 만료 스케줄러 장기 트랜잭션 | Claude | 확인됨 | H |
| C3 | 프론트 폴링 종료와 복구 시작 시각이 지나치게 가까움 | Claude | 확인됨 (초안 단정 표현은 정정) | M |
| C4 | 보상 취소 지표가 시도인데 완료로 문서화됨 | Claude | 확인됨 | M |
| C5 | javadoc 위치 오류 | Claude | 확인됨 | L |
| C6 | 즉시 재시도가 복구 자격 시간보다 길어질 수 있음 | Claude | 도출됨 (미실측) | M |
| D1 | Redis 삭제 시점의 위험도 | 판단 갈림 | 정정 | H → M |

---

## 1. 양측이 함께 지적한 것

### B1. 복구 작업 claim 없음 (H)

> 구현 갱신(2026-08-21): 결제 행 비관적 잠금으로 UUID token과 30초 lease를 claim하고,
> 성공·백오프 반영 시 token 소유권을 검증하도록 구현했다. 동시 claim H2 통합 테스트도 추가됐다.
> 동일 테스트를 MariaDB 11.4 전용 DB에서도 실행해 두 작업자 중 하나만 claim하는 것을 확인했다.
> lease 만료 직전의 장시간 작업 및 프로세스 강제 종료 검증은 우선순위 14번에 남긴다.

`findRecoverable()`은 대상 목록만 조회하고 "누가 처리 중인지" 표시하지 않는다. 실패했을 때만 `nextRecoveryAt` 백오프가 찍히고, **처리 중에는 아무 표시가 없다.**

```java
// PaymentRecoveryService.recoverStuckCancelations
List<Payment> stuck = findRecoverable(CANCELING, minAge);
for (Payment payment : stuck) {
    recoverCancelation(payment);   // 내부에서 paymentGateway.cancel() 을 먼저 호출
```

그래서 다음이 같은 결제를 동시에 선택할 수 있다.

- 60초 주기 스케줄러와 수동 복구 API
- 여러 애플리케이션 인스턴스의 스케줄러
- 같은 인스턴스에서 실행이 겹친 경우

각 작업자가 PG 취소를 호출한다. **A2(멱등키 없음)와 결합하면 중복 취소 위험이 실제로 성립한다.**

### B2. 복구 API 권한 없음 + 타인 결제 정보 노출 (H)

`SecurityConfig`는 `anyRequest().authenticated()`이고 복구 API에 별도 제한이 없다. 즉 **로그인한 아무 사용자나** 복구를 강제 실행하고 전체 대상을 조회할 수 있다.

`PaymentRecoveryTargetResponse`가 노출하는 필드:

```text
memberId, reservationId, orderId, paymentKey, amount
```

타인의 `paymentKey`와 결제 금액이 그대로 나간다. `AGENTS.md` "보류된 결정"에 권한 분리는 등재돼 있지만, **조회 응답의 정보 노출 범위는 그 항목에 포함돼 있지 않다.**

### B3. `minAgeSeconds` 음수 미검증 (M)

```java
@RequestParam(name = "minAgeSeconds", defaultValue = "30") long minAgeSeconds
```

하한 검증이 없다. 음수를 넣으면 기준 시각이 미래가 되어 **정상 처리 중인 결제까지 복구 대상**에 들어간다. 컨트롤러 주석은 이 값이 "진행 중 환불과의 레이스를 막는 안전장치"라고 설명하는데, 정작 그 안전장치가 우회 가능하다.

B2와 결합하면 로그인 사용자 한 명이 진행 중인 환불을 중복 실행시킬 수 있다.

---

## 2. Codex가 지적하고 Claude가 놓친 것

### A1. `FULFILLMENT_FAILED` 자동 복구 공백 (H) — 가장 중요

영구 실패 보상 취소는 각각 별도 `REQUIRES_NEW` 트랜잭션으로 진행된다.

```text
APPROVED → FULFILLMENT_FAILED   (markFulfillmentFailed, 커밋)
→ 실패 이력 기록                 (recordFailure, 커밋)
→ FULFILLMENT_FAILED → CANCELING (markCanceling, 커밋)
→ PG 취소
→ 로컬 보상 마무리
```

첫 커밋 직후 프로세스가 종료되면 결제는 `FULFILLMENT_FAILED`에 남는다. 그런데 스케줄러가 훑는 상태는 `CONFIRMING`, `APPROVED`, `CANCELING` **뿐이다.**

**코드 확인 결과 Codex가 말한 것보다 나쁘다.** `FULFILLMENT_FAILED`는 운영 조회 API에서도 막혀 있다.

```java
private void validateRecoveryTargetStatus(PaymentStatus status) {
    if (status != PaymentStatus.CANCELING && status != PaymentStatus.APPROVED) {
        throw new IllegalArgumentException("Only CANCELING or APPROVED payment can be queried as recovery target.");
    }
}
```

즉 **자동 복구도 안 되고, 운영자가 목록으로 볼 수도 없다.** 돈은 승인됐는데 예약 확정도 보상 취소도 안 된 건이 조용히 남는다.

`grep FULFILLMENT_FAILED`로 확인한 전체 사용처는 enum 정의, 상태 전이 setter, `canceling()` 진입 허용 조건, `ready()`의 중복 결제 검사 목록뿐이다. **워크리스트가 존재하지 않는다.**

### A2. PG 취소에 고정 멱등키 없음 (H)

> 구현 갱신(2026-08-21): 결제별 고정 `cancellationIdempotencyKey` 저장과 Toss
> `Idempotency-Key` 전달이 구현되어 이 항목은 해결됐다.

`TossPaymentClient.cancel()`이 붙이는 헤더는 `Authorization` 하나뿐이다.

```java
return restClient.post()
        .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
        .header(HttpHeaders.AUTHORIZATION, authorizationHeader())
```

`PaymentRecoveryService`의 클래스 주석은 "gateway.cancel을 멱등으로 재호출한다"고 전제하지만, **그 전제를 성립시키는 장치가 없다.** 주석 자체도 "실 Toss 연동 시에는 Idempotency-Key가 추가로 필요하다"고 인정하고 있어, 현재는 가정 위에 서 있는 구조다.

### A3. 취소 응답을 검증하지 않음 (H)

> 구현 갱신(2026-08-21): 일반 환불·보상 취소·복구 취소의 공통 경로에서 식별 정보와 금액 및
> 최종 `CANCELED` 상태를 대조하도록 구현되어 이 항목은 해결됐다.

승인과 조회는 `paymentKey`·`orderId`·금액을 검증한다(`validateGatewayResult`, `validateLookupResult`). **취소만 반환값을 버린다.**

```java
paymentGateway.cancel(operation.paymentKey(), REFUND_CANCEL_REASON);   // 반환값 미사용
```

`PaymentCancelResult`는 `paymentKey`, `orderId`, `totalAmount`를 갖고 있는데도 아무 데서도 대조하지 않는다. 최종 PG 상태 필드는 아예 없다. 응답이 다른 주문을 가리켜도 로컬 결제를 `CANCELED`로 만든다.

### A4. 취소 timeout을 확정 실패로 처리 (H) — 부분 수정

> 구현 갱신(2026-08-21): timeout 후 PG 조회를 수행하고, `CANCELED`면 로컬 종결,
> `DONE`이면 동일 멱등키 재취소, 그 외에는 `GATEWAY_UNCERTAIN`을 유지하도록 구현되어 해결됐다.

수정 상태(2026-08-20): PG timeout/연결 단절을 `GATEWAY_UNCERTAIN`으로 구분하고 사용자 환불·보상
취소·복구 취소에서 `CANCEL_FAILED`로 확정하지 않도록 바꿨다. 결제는 `CANCELING`을 유지하며 실패
이력을 남기고 복구 대상으로 넘긴다. 안전한 재취소를 위한 고정 멱등키와 취소 응답 검증은 아직 남았다.

```java
try {
    paymentGateway.cancel(...);
} catch (RuntimeException exception) {
    paymentTransactionService.markCancelFailed(...);   // timeout 도 여기로 온다
```

**timeout은 "취소 실패"가 아니라 "결과 불명확"이다.** PG에서는 취소가 성공했을 수 있다. 그런데 `CANCEL_FAILED`는 자동 복구 대상이 아니므로 다음 상태가 사람 개입 전까지 고착된다.

```text
PG    : 취소 완료 (돈은 환불됨)
로컬  : Payment CANCEL_FAILED / Reservation RESERVED / ScheduleSeat RESERVED
```

승인 경로는 결과 불명확을 PG 조회로 해소하는데(`recoverConfirmingAfterGatewayException`), **취소 경로에는 같은 장치가 없다.** 비대칭이다.

### A5. `CANCEL_FAILED` 이후 사용자 출구가 완전히 막힌다 (H)

A4의 실제 파급이다. 4차 재검증에서 Claude가 도출했다. A4는 "사람 개입 전까지 고착된다"까지 적었으나,
**사용자 관점에서는 그보다 나쁘다.** 어떤 행동도 남아 있지 않다.

```text
환불 요청 → PG timeout → Payment CANCEL_FAILED / Reservation RESERVED / ScheduleSeat RESERVED
```

| 시도 | 결과 | 근거 |
|---|---|---|
| 환불 재시도 | 불가. 결제가 `APPROVED`가 아니라 조회에 실패한다 | `PaymentTransactionService.java:56` (확인됨) |
| 재결제 | 불가. `ready()`의 차단 목록에 `CANCEL_FAILED`가 있다 | `PaymentService.java:73` (확인됨) |
| 예약 취소 | 불가. 예약은 `RESERVED`인데 취소는 `HOLD`/`PAYMENT_PENDING`만 허용한다 | `Reservation.java:74` (확인됨) |
| 자동 복구 | 불가. 스케줄러는 `CANCELING`만 훑는다 | `PaymentRecoveryScheduler.java:29` (확인됨) |
| 화면 안내 | 없음. 빨간 "취소 실패" 배지만 뜨고 버튼이 사라진다 | `payment-summary-card.tsx:30` `refundable = status === "APPROVED"` (확인됨) |

좌석은 잡혀 있고 돈은 이미 나갔을 수 있는데 나갈 문이 없다. **완료 정의가 없애려는 "DB 직접 수정"이
정확히 이 지점에서 강제된다.**

다만 상태 기계는 이미 이 전이를 허용한다. `canceling()`이 `CANCEL_FAILED → CANCELING`을 받는다
(`Payment.java:166`, 확인됨). 호출자만 없다. 워크리스트나 관리자 명령 하나면 닫히므로 **구현 비용은 작다.**

우선순위 판단에서 A1과 비교할 점이 있다. A1(`FULFILLMENT_FAILED`)은 프로세스가 죽어야 발생하지만
**A5는 PG timeout 한 번이면 발생한다.** 결과는 같은 "사용자 갇힘"인데 발생 확률이 훨씬 높다.

### F1. 정상 완료된 `APPROVED` 결제가 매분 복구 대상에 다시 잡힌다 (H) — 수정 완료

수정 상태(2026-08-20): 자동 복구 배치와 관리자 복구 대상 조회 모두 예약 상태가
`PAYMENT_PENDING`인 `APPROVED`만 선택하도록 제한했다. 오래된 정상 완료
`APPROVED + RESERVED` 100건이 배치 크기를 먼저 채워도 실제 미완료 결제가 선택되는 저장소 테스트를 추가했다.

`PaymentStatus`에 **`APPROVED` 이후의 성공 상태가 없다**(`PaymentStatus.java`, 확인됨).

```text
READY → CONFIRMING → APPROVED    ← 여기가 성공의 최종 상태
```

따라서 정상 완료 결제와 확정이 미뤄진 결제를 **상태만으로 구분할 수 없다.**
`findRecoverable(APPROVED, minAge)`는 둘을 똑같이 선택한다.

복구 성공 처리도 상태를 바꾸지 않는다.

```java
public void resetRecovery() {
    this.recoveryRetryCount = 0;       // 정상 결제는 이미 0
    this.nextRecoveryAt = null;        // 이미 null
    this.manualReviewRequired = false; // 이미 false
}
```

값이 그대로라 Hibernate가 UPDATE를 발행하지 않고, `updatedAt`이 유지되므로 **다음 실행에서 또
선택된다**(`Payment.java:218`, 확인됨). 영구 반복이다.

**단순 낭비가 아니라 자동 복구를 무력화한다.** 두 가지 때문이다.

- **기아가 성립한다.** 배치 크기가 100이고 정렬이 `order by p.updatedAt asc`다
  (`PaymentRecoveryService.java:52`, `PaymentRepository.java:43`, 확인됨). **가장 오래된 것부터**
  집으므로, 정상 완료 결제가 100건 쌓이면 배치를 영구 점유하고 진짜 막힌 신규 건은 순번이 오지 않는다.
- **지표가 오염된다.** `markRecovered()`가 `paymentMetrics.recovered(APPROVED)`를 호출하므로
  `payment_recovery_total{status="APPROVED",outcome="recovered"}`가 매분 정상 결제 수만큼 증가한다.
  대시보드는 "복구가 활발히 동작 중"으로 보이고, 이 지표를 근거로 한 판단이 전부 뒤집힌다.

해결은 상태만으로 대상을 고르지 않는 것이다.

- 예약 상태를 결합한다: `Payment APPROVED AND Reservation PAYMENT_PENDING`
- 또는 결제에 `fulfillmentCompletedAt` 같은 명시적 완료 표식을 둔다

이 항목은 4차까지 양측 모두 놓쳤다. **우선순위 최상단이다.** 이것이 열려 있으면 claim(B1)을 넣어도
정상 결제를 claim하게 되므로 이후 개선이 의미를 잃는다.

### F2. 승인 API가 재진입에 멱등하지 않다 (H) — 수정 완료

수정 상태(2026-08-20): 동일한 `memberId + orderId + paymentKey + amount` 재요청은 기존 상태에서
이어간다. `APPROVED`는 PG confirm 없이 예약 확정만 재개하고, `CONFIRMING`은 PG 조회에서 `DONE`이
확인된 경우에만 확정한다. 즉시 조회의 `NOT_FOUND`는 첫 요청과의 경합 가능성이 있으므로 202로
유지한다. `paymentKey` 또는 금액이 다르면 거절한다.

`confirming()`이 `validateReady()`를 호출하므로 결제가 `READY`가 아니면 실패한다
(`Payment.java:142`, 확인됨). `IllegalStateException`은 409로 매핑된다.

프론트는 같은 페이지 세션에서는 `useQuery` 캐시로 중복 요청을 막지만, **새 페이지 로드에서는
캐시가 비어 있어 다시 요청한다.** 다음 상황이 해당한다.

- 승인 응답을 받기 전 새로고침
- 탭 종료 후 Toss 성공 URL 재진입
- 네트워크에서 응답만 유실
- 다른 브라우저에서 같은 성공 URL 접근

과금 중복은 막히지만 **사용자에게는 결제 실패로 보인다.** 특히 `CONFIRMING`이면 복구 최소 나이가
10분이라 그동안 폴링 화면에도 진입하지 못한다.

같은 `orderId` + `memberId` + `paymentKey` + `amount` 재요청에는 현재 상태를 돌려주는 편이 맞다.

```text
APPROVED + RESERVED         → 기존 결과로 200
APPROVED + PAYMENT_PENDING  → 202
CONFIRMING                  → PG 조회 후 결과 반환하거나 202
paymentKey/amount 불일치     → 충돌로 거절
```

### F3. 환불 API가 재요청에 멱등하지 않다 (M) — 수정 완료

수정 상태(2026-08-20): `CANCELING` 재요청은 PG 취소 없이 202, 사용자 환불이 완료된
`CANCELED + REFUNDED`는 기존 결과로 200을 반환한다. `CANCEL_FAILED`는 고정 멱등키 검증 전까지
자동 재취소하지 않고 수동 검토 대상으로 유지한다. 환불 시작의 잠금 순서도 결제→예약으로 통일했다.

`validateRefundable()`이 `RESERVED`만 허용하므로(`PaymentTransactionService.java:54`, 확인됨),
환불이 성공한 뒤 응답만 유실되어 사용자가 다시 누르면 409가 난다. 화면 문구는 이렇다
(`me/payments/page.tsx:96`, 확인됨).

```text
환불할 수 없는 결제 상태입니다. 목록을 새로고침했습니다.
```

실제로는 환불이 성공했으므로 잘못된 안내다.

> **심각도 판단이 갈린다.** Codex는 M~H로 봤고 Claude는 **M**으로 본다.
> `useRefundTossPayment`의 `onSettled`가 성공·실패와 무관하게 `myPayments`를 무효화하므로
> (`queries.ts:66`, 확인됨) **잘못된 문구가 뜬 직후 목록이 "환불됨"으로 갱신된다.**
> 문구는 틀렸지만 사용자의 상태 오인이 지속되지 않는다. 고쳐야 하지만 순위는 뒤여도 된다.

### F4. PG 호출에 애플리케이션 차원의 시간 상한이 없다 (H) — 수정 완료

수정 상태(2026-08-20): Toss `RestClient` 요청 팩토리에 연결 3초, 응답 읽기 5초 timeout을 설정했다.
`ResourceAccessException`은 성공·실패를 단정할 수 없는 전용 예외로 변환한다.

```java
this.restClient = restClientBuilder
        .baseUrl("https://api.tosspayments.com")
        .build();
```

`baseUrl`만 설정하고 connect/read timeout이 없다(`TossPaymentClient.java:34`, 확인됨).
`application.yaml`에 `spring.http.client` 설정도 없다(확인됨).

PG 연결이 비정상적으로 지연되면 사용자 HTTP 스레드가 장기 점유되고, 단일 스케줄러 스레드가 PG 호출
하나에 묶여 뒤의 복구 전체가 지연된다.

**C6과 같은 뿌리다.** C6은 DB 락 대기(50초 × 3회), F4는 PG 호출 대기이며 둘 다 "시간 상한이 통제되지
않음"이다. 합치면 confirm 한 번이 수 분을 쓸 수 있다.

또한 **claim(B1) 설계의 선행 조건이다.** claim lease는 PG 최대 호출 시간보다 충분히 길어야 하고,
lease가 만료된 뒤 늦게 끝난 작업자가 결과를 덮지 못하도록 claim token 검사도 필요하다.
호출 상한이 정해지지 않으면 lease 길이를 정할 수 없다.

---

## 2-1. 8차 재검증에서 추가된 것

### G1. 예약 취소 API가 `PAYMENT_PENDING`을 받아 좌석을 풀지만 결제는 건드리지 않는다 (H) — 수정 완료

수정 상태(2026-08-20): 일반 예약 취소 도메인 전이를 `HOLD` 전용으로 제한했다. 결제 실패 후
내부 보상 취소는 별도 메서드로 분리해 `PAYMENT_PENDING` 정리 권한을 사용자 API와 구분했다.
`PAYMENT_PENDING + CONFIRMING` 직접 취소가 예약·결제·좌석을 변경하지 않는 통합 테스트를 추가했다.

`ready()` 경로와 사용자 취소 경로를 다시 훑다 나왔다. 지금까지 confirm·복구에 집중하느라 덜 본 영역이다.

사용자 취소 API `PATCH /reservations/{reservationId}/cancel`은 노출돼 있고
(`ReservationController.java:53`, 확인됨), 도메인 전이는 `PAYMENT_PENDING`도 허용한다.

```java
public void cancel() {
    if (this.status != ReservationStatus.HOLD && this.status != ReservationStatus.PAYMENT_PENDING) {
        throw new IllegalStateException("Only hold or payment pending reservation can be canceled.");
    }
    this.status = ReservationStatus.CANCELED;
}
```

(`Reservation.java:73`, 확인됨)

서비스는 예약을 취소하고 **좌석을 즉시 `AVAILABLE`로 되돌린 뒤**, 결제는 `READY`만 취소한다.

```java
reservation.cancel();                       // ReservationService.java:200
scheduleSeat.available();                   // :203
cancelReadyPayments(reservation.getId());   // :204  → List.of(PaymentStatus.READY) 만 대상 (:213)
```

(확인됨)

즉 결제가 `APPROVED`이거나 `FULFILLMENT_FAILED`인 상태에서 이 API를 호출하면
**좌석은 풀려 재판매 가능해지는데 결제는 그대로 남는다.** 프론트는 `HOLD`에만 취소 버튼을 노출하지만
(`reservation-summary-card.tsx:49`, 확인됨) API는 직접 호출할 수 있다.

파급은 진입 경로에 따라 갈린다. 하위 방어를 확인한 결과 앞의 두 경우는 예약 확정 실패를 감지해
**자동 보상 취소 경로에 진입한다.** 다만 A2~A5가 아직 열려 있으므로 보상 취소의 최종 성공까지
보장되는 것은 아니다.

| 진입 상황 | 이후 | 현재 종결 보장 |
|---|---|---|
| confirm 진행 중(PG 왕복) | `finalizeApprovedPayment`가 `confirmPaid()`에서 실패 → 영구 오류 → 보상 취소 시도 | 취소 성공 시 종결. 취소 실패·timeout이면 `CANCEL_FAILED` 고착 가능 |
| 202 확정 대기(F1 대상) | 복구 스케줄러가 같은 경로를 타 보상 취소 시도 | 취소 성공 시 종결. A2~A5의 영향을 동일하게 받음 |
| **A1 고아(`FULFILLMENT_FAILED`)** | **복구 대상이 아니라 아무도 처리하지 않는다** | **종결되지 않음** |

세 번째가 문제다. **좌석은 남에게 팔리고 돈은 환불되지 않는다.**

자동 보상 경로에 진입하는 두 경우에도 문제가 남는다. 사용자가 "취소"를 눌렀는데 결과가
`cancellationType = FULFILLMENT_COMPENSATION`으로 기록된다. 사용자 요청 환불이 시스템 보상 취소로
분류되므로 **정산·대사 관점에서 원인이 왜곡된다.**

해결 방향은 **`PAYMENT_PENDING` 취소 거부로 고정한다.**

- 예약 취소 API는 `HOLD`만 허용한다.
- `PAYMENT_PENDING`은 결제 결과를 안전하게 판단할 수 없으므로 409로 거절한다.
- 결제와 예약 확정이 끝나 `RESERVED`가 되면 기존 환불 API를 사용한다.
- 프론트는 이미 `HOLD`에만 취소 버튼을 노출하고 `PAYMENT_PENDING`에는 처리 중 안내만 보여주므로
  화면 변경은 안내 문구 점검 외에는 필요하지 않다.

`PAYMENT_PENDING` 취소를 허용하려면 단순히 `APPROVED` 이상을 `USER_REFUND`로 넘겨서는 안 된다.
취소 시점의 결제가 `CONFIRMING`일 수 있어 PG 승인 결과가 불명확하고, 기존 `finalizeRefund()`는
`RESERVED` 예약만 처리하므로 이미 `CANCELED`로 바꾼 예약에는 사용할 수 없다. 취소 의도 저장,
PG 대사, 승인 여부별 분기, 별도 로컬 마무리가 필요해 현재 범위에서는 채택하지 않는다.

결론적으로 "좌석만 풀고 결제는 두는" 현재 조합은 제거하고, 결제 진행 중 취소는 결제 상태가 종결된
뒤 의미가 정해진 환불 유스케이스로만 처리한다.

---

## 2-2. 9차 최종 검증에서 추가된 것

### H1. 결제 준비 `ready` 응답 유실 후 재진입이 막힌다 (M)

> 구현 갱신(2026-08-21): 동일 예약의 기존 `READY` 결과 재사용, 진행된 결제 차단, 현재 checkout과의
> 회원·금액·PG 대조 및 H2 DB 동시 요청 테스트가 추가되어 이 항목은 해결됐다.

`PaymentService.ready()`는 예약 행을 잠그고 활성 결제 존재 여부를 확인한 뒤 매번 새로운 `orderId`와
`READY` 결제를 만든다. 그런데 이미 `READY`가 존재하면 기존 결과를 반환하지 않고 409로 거절한다.

```text
ready 요청
→ READY 결제 생성·커밋
→ HTTP 응답만 유실
→ 사용자가 체크아웃에서 다시 "결제 준비" 클릭
→ Payment already exists (409)
```

(`PaymentService.java:65-95`, 확인됨)

프론트는 `ready` 응답을 컴포넌트 로컬 상태에만 저장하고 기존 `READY` 결제를 조회하는 경로가 없다
(`checkout-client.tsx:10-25`, 확인됨). 따라서 과금 위험은 없지만 사용자가 내 예약에서 해당 선점을
직접 취소해 다시 시작하거나 선점 만료를 기다리지 않는 한 결제창을 열 수 없다. 완료 정의가 네트워크
응답 유실을 자동 복구 대상으로 두므로 포함한다.

해결 방향은 `ready` 재요청 멱등성이다.

```text
같은 memberId + reservationId 의 READY 결제가 이미 존재
  → 기존 paymentId / orderId / amount 를 그대로 200 반환

기존 READY 금액과 현재 좌석 가격이 다름
  → 기존 결제를 재사용하거나 새 결제를 만들지 않고 충돌로 거절

CONFIRMING 이상 활성 결제가 존재
  → ready 를 재생성하지 않고 현재 결제 상태에 맞는 안내 반환
```

예약 행 비관적 락으로 같은 예약의 동시 `ready` 요청을 직렬화하되, DB 제약 또는 동일 조건의 동시성
테스트로 결제 한 건만 생성되는 것을 증명한다.

### H2. PG 상태 불명확 이탈에 실패 이력이 없다 (M) — 수정 완료

수정 상태(2026-08-20): 호출 예외뿐 아니라 정상 조회 응답의 `UNKNOWN` 등 불명확 상태도
`GATEWAY_UNCERTAIN` 실패 이력으로 남긴 뒤 백오프한다.

`recoverStuckConfirmings()`에서 PG 조회 결과가 `DONE`도 확정 실패도 아니면 상태를 유지하고 백오프만
예약한다.

```java
// READY / IN_PROGRESS / WAITING_FOR_DEPOSIT / UNKNOWN
scheduleBackoff(payment);
failed++;
```

(`PaymentRecoveryService.java:97-99`, 확인됨)

조회 호출 자체가 예외를 던지면 catch에서 `RECOVERY_FAILED` 이력을 남기지만, 정상 응답으로 불명확 상태가
돌아온 경우에는 `recordFailure()`를 호출하지 않는다. 이 상태가 5회 반복되면
`manualReviewRequired=true`로 자동 복구에서 이탈하지만 운영자가 원인을 확인할 실패 이력이 없다.
이는 완료 정의의 다음 불변식과 충돌한다.

```text
판단 불가
  manualReviewRequired = true
  실패 이력 존재
  관리자 명령으로 처리 가능
```

매 조회마다 같은 실패 이력을 쌓기보다 **자동 복구 상한에 도달하는 순간** 마지막 PG 상태와 시도 횟수를
담은 `PG_STATUS_UNRESOLVED` 성격의 최종 이력 한 건을 남기는 편이 낫다. 필요하면 각 시도의 상태는
구조화 로그나 `lastGatewayStatus` 같은 진단 필드로 보존한다. 이력 저장 실패가 수동 개입 플래그 전환을
롤백시키지 않도록 트랜잭션 경계도 함께 정한다.

---

## 3. Claude가 지적하고 Codex가 다루지 않은 것

### C1. 락 획득 순서 역전 (H, 메커니즘 확인)

두 경로가 `payment`와 `reservation` 행 락을 반대 순서로 잡는다.

```text
결제 승인 (PaymentTransactionService.startConfirm)
  payment X-lock        findByOrderIdAndMemberId  @Lock(PESSIMISTIC_WRITE)
  → reservation X-lock  findByIdAndMemberIdForUpdate

만료 스케줄러 (ReservationExpireScheduler.expireHolds)
  reservation X-lock    findExpiredHoldsForUpdate
  → seat X-lock         findByIdForUpdate
  → payment 갱신        cancelReadyPayments (flush 시 X-lock)
```

경합 창은 **예약이 아직 `HOLD`인 구간**이고, 그것이 정확히 `startConfirm`이 `HOLD → PAYMENT_PENDING`을 바꾸는 순간이다. 만료 직전에 결제를 시작하면 AB-BA 데드락 조건이 성립한다.

데드락의 처리 방식은 발생 지점에 따라 다르다.

- PG 승인 후 `finalizeApprovedPayment()`에서 발생하면 `TransientDataAccessException` 분류와 즉시 재시도·자동 복구 대상이 된다.
- `startConfirm()`에서 발생하면 현재 재시도 래퍼 바깥이므로 해당 confirm 요청이 실패한다. 트랜잭션은 롤백되어 결제 `READY`, 예약 `HOLD`가 유지되고 클라이언트의 재요청이 필요하다. PG 호출 전이므로 중복 과금 위험은 낮다.
- 만료 스케줄러에서 발생하면 해당 스케줄 실행이 롤백되고 다음 실행을 기다린다.

따라서 데드락이 모두 자동 재시도된다고 볼 수는 없다. 실제 발생 지점별 테스트와 함께 락 순서 자체를 통일해야 한다.

> **교차 검증 기록.** 이 구분은 Codex가 추가했고 Claude의 초안을 정정한 것이다.
> 초안은 "데드락은 분류기가 재시도로 보내므로 치명적이지 않다"고 적었으나 **사실과 다르다.**
> 코드 확인 결과 `retryOnTransient`가 감싸는 것은 `finalizeApprovedPayment`,
> `finalizeRefund`, `finalizeFulfillmentCompensation` 세 곳뿐이고(`PaymentService:205,209,213`),
> `startConfirm`은 `confirm()`의 첫 문장으로 래퍼 밖에 있다(`PaymentService:107`).

여기에 한 가지를 덧붙인다. `GlobalExceptionHandler`에는 `TransientDataAccessException` 매핑이 없다.
따라서 `startConfirm` 데드락은 마지막 `Exception` 핸들러로 떨어져 **`500 Internal Server Error`로 나간다.**
재시도하면 해소될 조건인데 클라이언트는 서버 오류를 받는다.

프론트는 `ApiError`가 `Error`를 상속하므로 응답 본문의 `message`를 그대로 표시한다. 즉 화면에는
**`Internal server error.`** 가 뜬다. `"결제 승인에 실패했습니다."`는 `Error` 객체가 아닐 때만 쓰는
fallback이다. 락 순서를 통일하기 전이라도 이 매핑은 별도로 볼 필요가 있다.

실제 데드락 발생은 재현하지 않았다. 코드상 락 순서가 반대라는 사실만 확인했다.

### C2. 만료 스케줄러 장기 트랜잭션 (H)

```java
@Transactional
public void expireHolds() {
    for (int batch = 0; batch < 10; batch++) {   // 100건 × 10배치
```

배치 10회가 도는 동안 락을 놓지 않는다. 만료가 몰리면 최대 1,000개 예약 + 1,000개 좌석 행이 잠긴 채 유지되고, 해당 좌석 선점 요청이 모두 대기한다. C1의 데드락 창도 그만큼 넓어진다.

배치 단위로 트랜잭션을 끊으면 해소된다.

### C3. 프론트 폴링 종료와 복구 시작 시각 충돌 (M)

```text
프론트  RESERVATION_POLL_TIMEOUT_MS = 60_000    (event_ticketing_frontend)
백엔드  STUCK_APPROVED_MIN_AGE      = 1분
```

복구 대상 자격이 생기는 시점과 프론트가 폴링을 포기하는 시점이 너무 가깝다.

```text
T1   markApproved 커밋            Payment.updatedAt 기록
     ↓ finalizeApprovedPayment 최대 3회 (sleep 100ms + 200ms, 각 시도의 DB 대기 별도)
     ↓ recordFailure 저장
T4   서버가 202 반환
T6   브라우저 수신·렌더 후 타이머 시작

복구 자격  T1 + 60초   findRecoverable: updatedAt < now - STUCK_APPROVED_MIN_AGE(1분)
폴링 종료  T6 + 60초   RESERVATION_POLL_TIMEOUT_MS = 60_000
```

**항상 `T1 < T6`이므로 복구 자격이 폴링 종료보다 먼저 발생한다.** 그 사이에 스케줄러가 실행되면
사용자가 타임아웃 전에 확정 결과를 볼 수 있다. 다만 스케줄러가 `@Scheduled(fixedDelay = 60000)`이라
자격 발생과 위상이 무관하므로, 대부분의 위상에서는 복구가 폴링 종료 이후에 시작된다.

정리하면 이렇다.

> 현재 상수 조합에서는 첫 자동 복구가 프론트 폴링 제한 안에 실행될 가능성이 낮고, 복구에 성공하더라도
> 사용자가 먼저 지연 안내를 볼 가능성이 높다. 다만 절대적인 선후 관계는 아니다.

> **교차 검증 기록 — 합의됨.**
> Claude 초안은 "구조적으로 프론트가 항상 먼저 포기한다"고 단정했으나 **틀렸다.**
> `T1`(승인 커밋)과 `T6`(프론트 타이머 시작)을 같은 시점으로 놓고 계산한 오류다.
> 실제로는 즉시 재시도 sleep(300ms), 각 시도의 DB 대기, 실패 이력 저장, HTTP 응답, 브라우저
> 렌더링이 그 사이에 들어가므로 `T1 < T6`이다. Codex의 완화 표현이 맞다.

`STUCK_APPROVED_MIN_AGE`를 줄이거나 프론트 타임아웃을 늘려, **복구가 최소 한 번 실행된 뒤 포기**하도록
맞춰야 한다. 스케줄러 위상까지 감안하면 타임아웃만 늘리는 것으로는 부족할 수 있고, 최소 나이와
스케줄러 주기를 함께 조정하는 편이 확실하다. 최소 나이를 줄이는 선택은 정상 처리와의 충돌을 막을
claim 구현과 함께 판단한다.

### C6. 즉시 재시도가 복구 자격 시간보다 길어질 수 있음 (M)

C3을 검증하다 나왔다. "즉시 재시도는 짧고, 소진되면 복구 스케줄러가 이어받는다"는 모델의 전제가
락 대기 상황에서 깨진다.

```text
sleepBeforeRetry        100ms × attempt        →  3회 시도의 sleep 합계 300ms
innodb_lock_wait_timeout  50초 (실측)          →  각 시도의 DB 대기 상한
```

`finalizeApprovedPayment`는 `findByIdForUpdate`로 예약 행 락을 기다린다. 데드락은 즉시 감지되지만
**단순 락 대기는 타임아웃까지 최대 50초를 기다린다.** 3회 시도면 최악 약 150초다.

여기서 두 가지가 따라온다.

- **복구 자격(60초)이 즉시 재시도가 끝나기 전에 발생한다.** 스케줄러가 `finalizeApprovedPayment`를
  동시에 호출할 수 있다. 해당 메서드는 멱등하고 행 락을 잡으므로 정합성은 깨지지 않지만,
  "즉시 재시도 → 소진 후 위임"이라는 단계 구분이 실제로는 겹친다.
- **confirm HTTP 요청이 최대 150초 동안 톰캣 스레드를 점유한다.** 좌석 경합이 심한 순간에 이 경로가
  몰리면 스레드 풀이 잠식된다. 클라이언트 타임아웃과도 어긋난다.

즉시 재시도의 상한을 시간 기준으로 두거나(총 대기 시간 예산), DB 락 대기 타임아웃을 이 경로에 맞게
짧게 잡는 편이 맞다. 현재는 시도 횟수만 제한하고 있어 실제 소요 시간이 통제되지 않는다.

이 항목은 실측하지 않았다. `innodb_lock_wait_timeout` 값과 코드 경로로 도출한 상한이다.

### C4. 보상 취소 지표가 시도인데 완료로 문서화됨 (M)

```java
paymentMetrics.compensated("confirm");
paymentTransactionService.markCanceling(...);   // 여기서 실패해도 이미 카운트됨
```

PG 취소가 실패해도 증가한다. `docs/monitoring.md`에는 "승인된 결제를 되돌린 보상 취소"로 적혀 있어 완료 건수처럼 읽힌다. 문구를 "시도"로 바꾸거나 성공 시점으로 옮겨야 한다.

### C5. javadoc 위치 오류 (L)

`PaymentTransactionService.scheduleRecoveryBackoff`에서 javadoc이 `@Transactional`과 메서드 선언 사이에 들어가 javadoc으로 인식되지 않는다. 바로 위에 원래 javadoc이 따로 있어 블록이 두 개다.

---

## 4. 판단이 갈린 것

### D1. Redis 선점 키 삭제 시점의 위험도 (H → M으로 정정)

`docs/todo.md` 12번에 이렇게 적혀 있다.

> Redis 선점이 1차 관문이므로 **다른 사용자가 같은 좌석을 다시 선점할 수 있다.**

**이 서술은 과장이다.** DB 조건부 업데이트가 뒤에서 막는다.

```java
update ScheduleSeat s set s.status = :holdStatus
where s.id = :id and s.scheduleId = :scheduleId and s.status = :availableStatus
```

Redis 키가 유실돼도 좌석이 DB에서 `HOLD`/`RESERVED`면 이 업데이트가 0행이라 선점이 거부된다. **이중 선점은 발생하지 않는다.**

실제 결과는 "Redis 키만 유실"이고, 다음 선점 시도는 DB에서 정상적으로 막힌다. 커밋 이후로 옮기는 것은 여전히 옳지만 **티어 H가 아니라 M이고 우선순위도 낮다.**

이 항목은 Claude가 작성했으므로 Claude 측의 자기 정정이다. `docs/todo.md` 12번 본문 갱신이 필요하다.

### D2. 완성도 평가

Codex는 "자동 복구 시스템 기준 약 70%"로 평가했다. 이 수치 자체는 검증 대상이 아니지만, **A1을 반영하면 더 낮게 볼 근거가 있다.**

`FULFILLMENT_FAILED` 공백은 "중단돼도 반드시 종결된다"는 성질을 정면으로 깨는 구멍이고, 자동 복구의 핵심 주장에 해당한다. 나머지가 아무리 갖춰져도 이 하나가 열려 있으면 "자동 종결"을 주장할 수 없다.

---

## 5. 설계 문서와 구현의 괴리

Codex는 A1을 "기존 TODO에 명시되지 않은 실제 복구 구멍"이라고 했다. **정확하지 않다.**

`docs/payment-cancellation-recovery.md` §4.4에 이미 이렇게 적혀 있다.

> 첫 번째 트랜잭션 이후 프로세스가 종료돼도 예약은 `COMPENSATION_PENDING`이라 좌석이 만료되지 않는다.
> **`FULFILLMENT_FAILED` 워크리스트가 취소 시작을 이어간다.**

즉 **설계에는 있는데 구현되지 않았다.** `docs/todo.md`에 없을 뿐이다.

같은 절이 전제하는 `COMPENSATION_PENDING` 예약 상태도 구현에 없다. 현재 `ReservationStatus`는 `HOLD`, `PAYMENT_PENDING`, `RESERVED`, `EXPIRED`, `CANCELED`, `REFUNDED` 여섯 개다.

`payment-cancellation-recovery.md`는 **목표 설계이지 현재 구현 설명이 아니다.** 이 점이 문서에 명시돼 있지 않아 읽는 사람이 구현된 것으로 오해할 수 있다. 문서 서두에 구현 상태를 표시하거나, 구현된 부분과 남은 부분을 갈라 적어야 한다.

---

## 6. 통합 우선순위

두 리뷰의 우선순위를 합치고 확인된 심각도로 재정렬했다.

```text
1.  정상 APPROVED + RESERVED 를 복구 대상에서 제외   F1   이것이 열려 있으면 이후 개선이 무의미하다
2.  막다른 상태 제거                              A1+A5 FULFILLMENT_FAILED / CANCEL_FAILED
2-1 예약 취소 API 의 PAYMENT_PENDING 처리          G1   좌석만 풀고 결제를 두는 조합 제거
3.  PG 호출 connect/read/전체 timeout 설정         F4   claim lease 길이의 선행 조건
4.  승인 API 재요청 멱등성                         F2
4-1 결제 준비 ready 재요청 멱등성                  H1   응답 유실 후 체크아웃 재진입 보장
5.  취소 고정 멱등키 저장·재사용                    A2
6.  취소 응답 검증 + timeout 후 PG 상태 조회        A3+A4
7.  복구 claim (lease + token)                   B1   3번이 정해져야 lease 길이를 정할 수 있다
8.  즉시 재시도 소요 시간 통제                      C6   시도 횟수가 아니라 총 대기 예산으로 제한
9.  관리자 수동 검토 큐 + 의미 기반 명령 + 이탈 이력  H2   2번의 자동 종결이 포기한 뒤의 최종 경로
10. 복구 API ADMIN 제한 · 응답 정보 최소화 · 입력 검증 B2+B3
11. 락 순서 통일 · 만료 배치 트랜잭션 분리           C1+C2
12. 환불 API 재요청 멱등성                         F3
13. 프론트 상태별 다음 행동 안내 + 폴링 시각 정렬     C3
14. MariaDB 동시성·프로세스 중단 테스트                 ※ 테스트 인프라 결정이 선행 (아래 참조)
15. Toss sandbox 승인·조회·취소·멱등성 검증
16. 문서·지표 정정                                C4+C5+D1
```

이 순서는 Codex가 5차에 제안한 15단계를 기준으로 하되 두 곳을 옮겼다. 근거를 남긴다.

- **F4(PG timeout)를 6번에서 3번으로.** claim lease는 PG 최대 호출 시간보다 길어야 하므로,
  호출 상한이 정해지기 전에는 lease 길이를 정할 수 없다. Codex도 본문에서 같은 지적을 했으나
  순위에는 반영이 덜 됐다.
- **F3(환불 멱등성)을 8번에서 12번으로.** 프론트가 `onSettled`로 목록을 자동 갱신하므로 잘못된
  문구가 지속되지 않는다(F3 절 참조). 고쳐야 하지만 다른 H 항목보다 뒤여도 된다.

16번의 불일치는 아래 커밋들에서 유입된 것으로 확인됐고 수정 비용이 낮다. 먼저 처리해도 좋다.

> **교차 검증 기록 — 7차.** Codex는 "C4·C5·D1이 이번 수정에서 새로 생긴 문제가 아니다"라고
> 지적했으나 git 이력으로 확인한 결과, 각 문제가 처음 포함된 커밋은 다음과 같다. git 이력으로
> 확인할 수 있는 것은 커밋과 변경 내용까지이며 실제 작성 주체는 이 기록에서 단정하지 않는다.
>
> ```text
> C4  지표 시점 + docs/monitoring.md 문구   a0c0fd4  (PR #19)
> C5  scheduleRecoveryBackoff javadoc      a0c0fd4  (PR #19)
> D1  docs/todo.md 12번 "이중 선점" 문구     489429b  (PR #16)
> ```

5~6번은 서로 얽혀 있다. A4(timeout 시 PG 조회)를 구현하려면 A2(멱등키)가 있어야 재취소가 안전하고, A3(응답 검증)이 있어야 조회 결과를 신뢰할 수 있다. **묶어서 설계하는 편이 낫다.**

2번의 해결책은 하나로 고정하지 않는다.

- `FULFILLMENT_FAILED`를 명시적인 업무 상태로 유지할 필요가 있으면 별도 워크리스트로 자동 복구한다.
- 중간 상태의 장기 체류가 불필요하면 `FULFILLMENT_FAILED` 기록과 `cancellationType` 지정, `CANCELING` 전환을 하나의 로컬 트랜잭션으로 묶어 고아 상태가 생기지 않게 한다.

실패 이력 저장 실패가 핵심 상태 전이를 막지 않도록 상태 전이와 감사 이력의 결합 방식도 함께 결정해야 한다.

**2번에 A5를 함께 넣은 이유.** 초안은 `CANCEL_FAILED` 처리를 관리자 명령(당시 7번)으로 미뤘으나,
A1과 A5는 결과가 같은 "사용자 갇힘"이고 **A5의 발생 확률이 훨씬 높다.** A1은 프로세스가 죽어야
발생하지만 A5는 PG timeout 한 번이면 발생한다. 둘을 같은 순위에서 닫는다.

관리자 명령은 임의 상태 변경 API가 아니라 다음처럼 의미가 제한된 유스케이스로 제공한다.
2번(자동 종결)이 포기한 뒤의 최종 경로다.

```text
PG 상태 재조회
자동 복구 재개 (manualReviewRequired 해제)
고정 멱등키 기반 취소 재시도
PG 취소 완료 확인 후 로컬 환불 마무리
검토 완료 처리 (사유·처리자 기록 필수)
```

명령 이전에 **대상을 볼 수 있어야 한다.** 현재 조회 가능한 상태는 `CANCELING`, `APPROVED`뿐이다
(`PaymentRecoveryService.java:334`, 확인됨). 수동 검토 큐의 진입 조건과 큐에서 함께 보여줄 정보를
분리한다.

```text
큐 진입 대상
  manualReviewRequired = true
  또는 FULFILLMENT_FAILED / CANCEL_FAILED 등 자동 복구가 불가능한 명시적 고아 상태

큐에서 함께 표시할 정보
  미해결 실패 이력
  recoveryRetryCount / nextRecoveryAt
  결제·예약 식별자와 현재 상태
```

### 14번의 선행 조건 — 테스트 인프라 결정

현재 test 프로필은 **H2**다(`application.yaml`, 확인됨).

```yaml
url: jdbc:h2:mem:testdb;MODE=MariaDB;DATABASE_TO_LOWER=TRUE
```

claim, 데드락, `SELECT ... FOR UPDATE SKIP LOCKED`는 **H2에서 검증되지 않는다.** 락 구현이 다르다.
따라서 14번은 테스트 추가 작업이 아니라 **테스트 인프라 결정 변경이 선행돼야 하는 항목**이다.
"자동화 테스트는 도커 없이 H2로 돌린다"는 기존 결정과 충돌하므로 먼저 판단해야 한다.

선택지는 둘이다.

- `performanceTest`처럼 **MariaDB 전용 Gradle 태스크를 분리**하고 통합 테스트만 거기서 돌린다.
  기존 `test`는 H2 그대로 두므로 도커 없이도 대부분의 테스트가 돈다. 대신 통합 테스트는 도커가 필요하다.
- **Testcontainers를 도입**한다. CI에서도 동일하게 동작하지만 의존성과 실행 시간이 늘어난다.

### 신규 결제 필드의 운영 스키마 적용

취소 멱등키, claim lease/token, 필요 시 fulfillment 완료 표식과 마지막 PG 상태를 `Payment`에 추가하면
애플리케이션 코드만 배포해서는 안 된다. 현재 local 설정은 기존 스키마를 갱신하는 `ddl-auto: update`이고
test는 `create-drop`이다(`application.yaml`, 확인됨). 별도 prod 프로필과 운영 스키마 적용 절차는 아직
없으며, `docs/todo.md`에는 prod에서 명시적 스키마 관리 정책을 정할 목표만 적혀 있다(확인됨).

따라서 구현 범위에 다음을 포함한다.

```text
신규 컬럼의 null 허용 여부와 기본값 결정
복구 조회·claim 조건에 필요한 인덱스 설계
기존 Payment 데이터 backfill 또는 호환 규칙
운영 DB 적용 순서: 확장 스키마 → 호환 코드 배포 → 필요 시 제약 강화
rollback 시 신규 코드와 구버전 스키마의 호환 범위
```

포트폴리오 범위에서 migration 도구 도입을 미루더라도 실행 가능한 SQL migration과 적용 순서만큼은
저장소에 남긴다. 그렇지 않으면 목표대로 prod에 `validate`를 적용하는 순간 신규 필드를 포함한
애플리케이션이 기동하지 않는다.

---

## 7. 완료 정의

Codex가 제안한 범위 한정에 동의한다. 문서에 박아둘 기준은 다음과 같다.

> 카드 단건 전액 결제와 전액 환불을 대상으로 한다. 네트워크 오류, PG 응답 유실, 일시적 DB 장애,
> 프로세스 종료 및 중복 실행은 자동 복구한다. PG·로컬 데이터 불일치나 불변식 위반처럼 시스템이
> 안전한 결과를 판단할 수 없는 경우에만 관리자 개입 상태로 전환한다. 관리자는 DB를 직접 수정하지
> 않고 대사·재시도·로컬 마무리 명령을 통해 처리한다.

핵심은 **운영자 개입 0건이 아니라 운영자의 직접 DB 수정 0건**이다.

관리자 개입 여부는 결제 업무 상태와 분리한다. 자동 복구 상한을 넘겼거나 시스템이 안전한 결과를
판단할 수 없는 결제는 상태가 `CONFIRMING`, `APPROVED`, `FULFILLMENT_FAILED`, `CANCEL_FAILED`
중 무엇이든
`manualReviewRequired = true`여야 한다. 현재 `CANCELING`이 복구 상한을 넘으면
`CANCEL_FAILED`로만 바뀌고 이 플래그는 켜지지 않으므로(`Payment.exitAutoRecovery`, 확인됨),
구현할 때 함께 바로잡는다. 운영 큐는 특정 상태의 암묵적 의미가 아니라 이 플래그를 기준으로 삼는다.

**미해결 실패 이력은 큐 진입 조건이 아니다.** 정상적으로 백오프 재시도 중인 결제에도 미해결 이력이
남기 때문이다. `recoverStuckApprovals`의 일시적 실패 분기는 `recordRecoveryFailure`로 이력을
저장한 뒤 백오프를 예약하고(`PaymentRecoveryService.java:157`, `:296`, 확인됨), 그 이력은 자동 복구가
성공해야 `resolved`가 된다(`PaymentTransactionService.registerRecoverySuccess`, 확인됨).

따라서 "미해결 이력 OR `manualReviewRequired`"로 조회하면 **1/5회차 재시도 중인 건강한 자동 복구
대상까지 관리자 큐에 들어온다.** 조건을 분리한다.

```text
큐 진입 조건      manualReviewRequired = true
                 또는 자동 복구가 불가능한 명시적 고아 상태

미해결 실패 이력   큐 진입 조건이 아니라, 큐에 들어온 건의 원인·시도 내역을 보여주는 부가 정보
```

A1을 원자적 `CANCELING` 전환으로 해결하면 `FULFILLMENT_FAILED`는 고아 상태 조건에서 뺄 수 있다.

**감지 수단이 둘로 갈려 있다는 점도 함께 알아야 한다.** 엔티티 메서드
`Payment.recordRecoveryFailure`는 `CANCELING`이어도 이탈 시 `true`를 반환하므로
(`Payment.java:212`, 확인됨) 지표 `payment_manual_review_total{status="CANCELING"}`은
정상적으로 증가한다. 반면 플래그는 켜지지 않는다.

```text
Prometheus 지표          이탈을 감지한다        ○
DB manualReviewRequired  false 로 남는다        ×
```

즉 **알림은 울리는데 큐 조회에는 나오지 않는다.** 운영자는 "뭔가 이탈했다"는 신호만 받고 대상을 찾지
못한다.

다만 **지표와 큐가 같은 집합이 될 수는 없다.** `payment.manual.review`는 누적 `Counter`이고
(`PaymentMetrics.java:101`, 확인됨), 운영 처리가 끝나 `resetRecovery()`로 플래그가 꺼져도
(`Payment.java:218`, 확인됨) 카운터 값은 줄지 않는다. 검증해야 할 불변식은 "같은 집합"이 아니라
**모든 이탈 이벤트가 그 시점에 조회 가능한 운영 대상으로 연결되는가**다.

```text
자동 복구 이탈 순간    manualReviewRequired = true
                      미해결 실패 이력 존재
                      운영 큐에서 조회 가능
                      manual review counter 1회 증가

운영 처리 완료 후      큐에서 제외
                      실패 이력 resolved
                      누적 counter 는 그대로 유지
```

### 사용자 기준을 함께 둔다

위 정의는 관리자 관점만 담고 있다. A5가 그 공백에서 나왔다. 관리자가 명령으로 해결할 수 있어도,
그동안 사용자가 빨간 배지만 보고 아무것도 할 수 없다면 완료로 보기 어렵다. 다음을 함께 기준으로 둔다.

> 사용자는 어떤 상태에서도 다음 행동을 안내받는다. 스스로 처리할 수 있으면 그 수단을 제공하고,
> 없으면 처리 중이라는 사실과 예상 경로를 보여준다. **어떤 화면에서도 막다른 길로 끝나지 않는다.**

검증은 화면 기준으로 한다. 결제 상태 8개와 예약 상태 6개 각각에 대해, 사용자가 볼 수 있는
다음 행동이나 안내가 있는지 확인한다.

### 관리자 화면은 범위 밖으로 둔다

관리자 명령은 **API까지만** 범위에 넣는다. 전용 화면은 만들지 않는다.

이 선택은 완료 정의를 만족시킨다. 관리자는 DB를 직접 수정하지 않고 정해진 명령만 실행하기 때문이다.
다만 실제 운영에서는 API를 직접 호출해야 하므로 편의성은 낮다. **의도적인 범위 제한임을 명시해 두어야
나중에 "미완성"으로 오해되지 않는다.**

범위 밖으로 명시할 것: 부분 취소, 가상계좌 환불, 다중 PG, 정산 원장, 결제 웹훅 전체, 자동 차지백,
관리자 전용 화면.

## 8. 테스트가 보장하지 못하는 영역

현재 178개 테스트는 상태 전이와 실패 분기를 촘촘히 덮는다. 반면 다음은 비어 있다.

| 영역 | 상태 |
|---|---|
| 로컬 상태 전이·로컬 후처리 멱등성 | 덮여 있음 |
| 외부 PG 취소 멱등성·중복 실행 | 없음 |
| 실패 경로 (보상 취소, PG 취소 실패, transient) | 덮여 있음 |
| 좌석 선점 동시성 | 덮여 있음 (`ReservationConcurrencyTest`) |
| 각 `REQUIRES_NEW` 사이 프로세스 종료 | 없음 |
| 스케줄러와 수동 복구 동시 실행 | 없음 |
| 락 순서·데드락 | 없음 |
| MariaDB 트랜잭션·락 실제 동작 | 없음 (테스트는 H2. 우선순위 14번의 선행 조건 참조) |
| 실제 Toss 승인·취소·조회 | 없음 (mock) |
| 동일 취소 반복 요청 | 없음 |
| 정상 완료 결제의 복구 배치 오염 | 저장소 배치 경계 테스트 추가 (F1) |
| 승인·환불 API 재진입 멱등성 | 승인·환불 재진입 테스트 추가 (F2, F3 완료) |
| PG 호출 시간 상한 | 없음 (F4) |
| `PAYMENT_PENDING` 예약 취소 차단 및 confirm 경합 | API 직접 호출 테스트 추가, MariaDB 동시 경합 테스트는 없음 (G1) |
| `ready` 응답 유실 후 동일 결과 재사용 | 단위 테스트 + H2 동시 요청 통합 테스트 추가 (H1 완료) |
| 불명확 PG 상태의 상한 이탈 이력 | 없음 (H2) |
| 신규 결제 필드의 운영 migration | 없음 |
| Redis 삭제와 DB 커밋 불일치 | 없음 |

중단 지점 검증은 다음 지점만 다뤄도 충분하다.

```text
CONFIRMING 커밋 후 종료
PG 승인 후 응답 유실
APPROVED 커밋 후 종료
FULFILLMENT_FAILED 커밋 후 종료      ← A1
CANCELING 커밋 후 종료
PG 취소 후 응답 유실                  ← A4
CANCEL_FAILED 이후 사용자 재시도 경로   ← A5
정상 완료 결제가 복구 배치에 재선택되지 않음  ← F1
승인 응답 유실 후 같은 성공 URL 재진입      ← F2
환불 응답 유실 후 재요청                   ← F3
PG 호출이 상한 시간 안에 끊김               ← F4
복구 작업자 claim 후 종료             ← B1
두 작업자가 동일 결제를 동시 선택      ← B1
claim lease 만료 후 다른 작업자가 재claim·완료하고, 기존 작업자의 늦은 완료 반영은 token 검사로 거절  ← B1
```

H1은 응답 유실을 같은 요청의 재실행으로 재현한다.

```text
최초 ready 와 동일 예약의 재요청
  → 같은 paymentId / orderId / amount 반환

동일 예약 ready 동시 요청
  → READY 결제 한 건만 존재하고 두 요청은 같은 결과를 받음

기존 READY 금액과 현재 좌석 가격 불일치
  → 기존 결과 재사용 및 신규 결제 생성 없이 충돌

ready 응답 유실 후 체크아웃 페이지 재진입
  → 기존 READY 결과로 Toss 위젯을 다시 열 수 있음
```

H2는 예외가 아닌 정상 PG 응답의 불명확 상태를 반복해 상한 이탈까지 확인한다.

```text
PG 상태 READY / IN_PROGRESS / WAITING_FOR_DEPOSIT / UNKNOWN
  → 승인·실패로 단정하지 않고 백오프
  → 상한 미만에는 자동 복구 대상 유지
  → 상한 도달 시 manualReviewRequired = true
  → 마지막 PG 상태와 시도 횟수를 포함한 미해결 실패 이력 존재
  → 운영 큐에서 결제와 이력을 함께 조회 가능
```

G1은 API 직접 호출과 confirm 경합을 함께 검증한다.

```text
HOLD 예약 취소
  → Reservation CANCELED / READY Payment CANCELED / ScheduleSeat AVAILABLE

PAYMENT_PENDING + CONFIRMING 상태에서 예약 취소 API 직접 호출
  → 409 / 예약·결제·좌석 변경 없음

PAYMENT_PENDING + APPROVED 상태에서 예약 취소 API 직접 호출
  → 409 / 예약·결제·좌석 변경 없음 / 기존 확정·복구 흐름 유지

confirm 과 예약 취소를 MariaDB에서 동시에 실행
  → 락 획득 순서와 무관하게 허용된 한 결과로 종결
  → ScheduleSeat AVAILABLE + 미종결 승인 결제 조합은 성립하지 않음
```

F1은 정상 완료 결제 한 건이 조회되지 않는지만 확인해서는 부족하다. **오래된 정상 완료 결제 100건과
실제 `APPROVED + PAYMENT_PENDING` 결제 1건을 함께 넣고**, 배치 크기 경계에서도 실제 복구 대상이
기아 없이 선택되는지 검증한다. 조회 조건은 `Payment APPROVED`만 보지 않고 예약 상태 또는 명시적인
fulfillment 완료 표식을 함께 사용해야 한다.

F2는 같은 요청의 성공 반환뿐 아니라 값 변조도 함께 확인한다.

```text
동일 memberId + orderId + paymentKey + amount 재요청
  APPROVED + RESERVED        → 기존 결과 200
  APPROVED + PAYMENT_PENDING → 기존 결과 202
  CONFIRMING                 → PG 대사 후 결과 반환 또는 202

동일 orderId에 paymentKey 또는 amount가 다른 재요청 → PG를 호출하지 않고 충돌로 거절
```

F4는 timeout 예외 발생 여부만 확인하지 않는다. confirm·cancel·lookup 각각이 정해진 시간 안에
종료되고, 결과 불명확 오류로 분류되어 대사 또는 자동 복구 상태로 넘어가는지 확인한다. 복구 작업 하나가
timeout 난 뒤에도 같은 스케줄 실행의 다음 대상이 계속 처리되는지도 검증한다.

각 검증의 최종 확인은 단순하다.

```text
성공     Payment APPROVED / Reservation RESERVED / ScheduleSeat RESERVED
환불     Payment CANCELED / Reservation REFUNDED 또는 CANCELED / ScheduleSeat AVAILABLE
판단불가  manualReviewRequired = true + 실패 이력 존재 + 관리자 명령으로 처리 가능
```

`CANCEL_FAILED`도 판단 불가 또는 자동 복구 상한 초과로 운영자에게 넘어간 상태라면 위 마지막 불변식을
동일하게 만족해야 한다. 상태명만으로 운영 큐에 우연히 노출되는 구조는 완료로 보지 않는다.
