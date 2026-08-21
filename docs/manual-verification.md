# Manual Verification

이 문서는 사람이 직접 실행하거나 눈으로 확인해야 하는 항목을 정리한다.
기능 구현 TODO는 `docs/todo.md`에서 관리한다.

## 코드 리뷰/분석

- 결제/예약 상태 전이 리뷰
- `CANCELING` 복구가 `PaymentCancellationType` 기준으로 올바르게 분기되는지 확인
- `CANCEL_FAILED`를 자동 재시도하지 않는 현재 정책이 화면/운영 흐름과 충돌하지 않는지 확인
- 테스트가 보장하지 못하는 크래시 구간 확인

## 로컬 실행 검증

- 회원 가입/로그인/토큰 재발급/로그아웃
- 이벤트/회차/좌석 생성과 조회
- Redis 기반 좌석 선점
- 예약 HOLD 만료
- 결제 전 예약 취소
- 결제 후 환불 API
- `CANCELING` 복구 수동 API
- 결제 승인 중 예약 `PAYMENT_PENDING` 전환
- `CONFIRMING` 장기 체류 결제 Toss 조회 기반 복구
- `APPROVED` 장기 체류 복구 스케줄러
- REST Docs 페이지 확인

## Toss 실연동 검증

화면 결제 플로우가 연결된 뒤 직접 확인한다.

- `/payments/toss/ready` 응답의 `clientKey`, `orderId`, `amount` 확인
- Toss 테스트 결제창에서 결제 성공
- successUrl에서 받은 `paymentKey`, `orderId`, `amount`로 `/payments/toss/confirm` 호출
- 결제 `APPROVED` 전환 확인
- 승인 처리 중 예약 `PAYMENT_PENDING` 전환 확인
- 예약 `RESERVED` 전환 확인
- 좌석 `RESERVED` 전환 확인
- 확정까지 끝난 경우 confirm 응답이 `200`인지 확인
- 확정이 미뤄진 경우(일시적 DB 오류) confirm 응답이 `202`이고, 결제는 `APPROVED`·예약은
  `PAYMENT_PENDING`으로 남는지 확인
- `202` 이후 예약 상세 폴링으로 `RESERVED` 전환이 되는지 확인 (자동 복구 동작)
- `202`를 받은 화면이 실패로 처리하거나 재결제를 유도하지 않는지 확인
- Toss confirm 응답 금액 필드 매핑 확인
- Toss confirm 응답의 `method`, `card`, `easyPay`, `receipt`, `approvedAt` 필드 매핑 확인
- 결제 상세/목록 응답의 카드사·매입사 표시명 매핑 확인
- Toss 결제 조회 응답의 `status`, `orderId`, `totalAmount` 필드 매핑 확인
- Toss cancel 응답 금액 필드 매핑 확인
- 결제 후 환불 E2E 확인

### Toss 조회 기반 `CONFIRMING` 복구 확인

화면 결제 플로우가 연결된 뒤 직접 확인한다. mock 테스트는 상태 분기만 검증하므로, 실제 Toss 응답 매핑과
운영에서 사람이 판단해야 하는 결과 불명확 상황은 여기서 확인한다.

- Toss 조회 API `GET /v1/payments/{paymentKey}` 응답이 `PaymentLookupResult`에 올바르게 매핑되는지 확인
- 조회 응답 `status=DONE`이면 결제 `APPROVED`, 예약 `RESERVED`, 좌석 `RESERVED`로 복구되는지 확인
- 조회 응답 `status=ABORTED`, `EXPIRED`, `CANCELED`이면 결제 `CONFIRM_FAILED`, 예약 `HOLD`로 복원되는지 확인
- 충분히 오래 지난 `CONFIRMING`에서 조회 결과가 `NOT_FOUND`일 때 결제 `CONFIRM_FAILED`, 예약 `HOLD`로 복원되는지 확인
- Toss 조회 자체가 네트워크 오류/5xx로 실패하면 결제 `CONFIRMING`, 예약 `PAYMENT_PENDING`이 유지되고 다음 복구 실행으로 이월되는지 확인
- `DONE` 응답의 `paymentKey`, `orderId`, `totalAmount`가 로컬 결제 정보와 다를 때 자동 확정하지 않고 실패로 격리되는지 확인
- 위 복구 케이스에서 `payment_failure` 이력이 기대한 타입으로 남는지 확인

### 복구 재시도 제어(백오프·상한) 확인

`Payment` 단위 테스트가 상한/이탈 로직을, `PaymentRepositoryTest`(@DataJpaTest)가 `findRecoverable`의
나이 가드·백오프·manualReview 제외·상태 필터를 검증한다. 아래는 테스트가 못 잡는 실제 시간 기반 동작과
스케줄러 연동을 로컬에서 눈으로 확인하는 항목이다.

- 복구가 반복 실패하면 `recoveryRetryCount`가 증가하고 `nextRecoveryAt`이 지수적으로 뒤로 밀리는지 확인
- `nextRecoveryAt`이 지나기 전에는 스케줄러가 같은 건을 다시 집지 않는지 확인
- 재시도 상한 도달 시 `CANCELING`은 `CANCEL_FAILED`로, `CONFIRMING`/`APPROVED`는 `manualReviewRequired=true`로 이탈하는지 확인
- `manualReviewRequired=true` 건이 이후 복구 스케줄러 대상에서 제외되는지 확인
- 복구가 성공하면 해당 결제의 미해결 `payment_failure`가 `resolved=true`로 종결되는지 확인
- 복구 대상 조회 API 응답에 `recoveryRetryCount`/`manualReviewRequired`/`nextRecoveryAt`이 노출되는지 확인

### 결제 취소 멱등성·중복 실행 확인

- 같은 결제의 일반 환불·자동 복구·수동 복구가 겹쳐도 Toss 취소 요청이 저장된 동일 멱등키를 사용하는지 확인
- 이미 취소된 Toss 결제를 다시 조회/취소할 때 로컬 상태가 `CANCELED`로 안전하게 종결되는지 확인
- 애플리케이션 다중 인스턴스에서 같은 `CANCELING` 결제를 동시에 복구해도 한 lease 소유자만 처리하는지 확인
- 실제 MariaDB에서 자동 스케줄러와 관리자 수동 복구가 동시에 실행될 때 중복 종결이나 상태 역전이 없는지 확인

### DB timeout 확인

- local MariaDB 신규 연결의 `@@innodb_lock_wait_timeout`이 3초인지 확인
- Hikari 연결 획득이 5초 안에 실패로 반환되는지 확인
- 행 잠금 경합과 장기 쿼리가 각각 JPA lock 3초, query 5초 상한 안에서 종료되는지 확인
- timeout 이후 복구 lease가 해제되거나 만료되어 다음 작업자가 재처리할 수 있는지 확인

## 동시성/부하 테스트

- Redis 기반 선점 k6 테스트
- 조건부 업데이트 기반 선점 k6 테스트
- 비관적 락 기반 선점 k6 테스트
- 같은 조건에서 요청 수, 동시 사용자 수, 평균 응답 시간, p95/p99, 성공률, 실패 사유 비교
- 환불 중복 요청이 중복 PG 취소로 이어지지 않는지 확인

## Docker/모니터링 검증

- Docker Desktop 설치
- `docker compose -f docker-compose.monitoring.yml up -d`
- Prometheus target UP 확인
- Grafana datasource 연결 확인
- Grafana dashboard 표시 확인
- k6 테스트 중 HTTP/JVM/Tomcat/HikariCP 지표 확인

## 문서 확인

- `README.md` 실행 방법 확인
- `docs/payment.md`와 실제 결제 흐름 일치 여부 확인
- REST Docs 생성 결과 확인
- 프론트엔드에서 필요한 API 요청/응답 예시 확인
