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
- 결제 전 예약 취소
- 만료된 선점 예약 처리 스케줄러

### 결제/환불

- Toss 결제 준비 API
- Toss 결제 승인 confirm 서버 검증
- 결제 승인 후 예약/좌석 확정
- 결제 승인 시작 시 예약 `PAYMENT_PENDING` 전환
- `CONFIRMING` 장기 체류 결제 Toss 조회 기반 자동 복구 스케줄러
- 예약 확정 실패 시 보상 취소 시도
- confirm 실패 시 예약 `PAYMENT_PENDING`을 `HOLD`로 복원
- `APPROVED` 장기 체류 결제 자동 복구 스케줄러
- 결제 후 환불 API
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
부분 구현 (재시도 제어 substrate 구현, CANCEL_FAILED 자체 자동 재구동은 보류)
```

현재 결정:

```text
재시도 카운트/백오프/상한은 Payment(recoveryRetryCount, nextRecoveryAt, manualReviewRequired)에 둔다.
payment_failure는 append-only 감사 이력으로 유지하고 재시도 기준 데이터로 쓰지 않는다.
CANCEL_FAILED는 PG 취소 호출 자체가 반복 실패한 상태라 자동 재구동하지 않는다.
수동 운영 처리 영역으로 두고, Toss 실연동(멱등성 검증) 이후 재처리 정책을 정한다.
```

구현됨:

- 재시도 횟수 상한 (기본 5회)
- 지수 백오프 (1분 시작, 상한 15분)
- 상한 초과 시 자동 대상 이탈 (CANCELING→CANCEL_FAILED, CONFIRMING/APPROVED→manualReviewRequired)
- 재시도 카운트는 `Payment.recoveryRetryCount` (감사 이력과 분리)

구현 필요:

- Toss 취소 멱등성 검증 (Toss 실연동 영역)
- 이미 취소된 결제 응답 처리 (Toss 실연동 영역)
- `CANCEL_FAILED` 자체를 다시 자동 취소하는 재구동 스케줄러
- `manualReviewRequired` 해제(재개) 운영 API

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

- 반복 실패 알림 (메트릭/Slack 등 관측 인프라)
- `manualReviewRequired` 장기 체류 대상 전용 조회/알림

### 3. 관리자/사용자 권한 분리

상태:

```text
미구현
```

구현 필요:

- 회원 role 모델 추가
- JWT claim에 role 포함
- 관리자 API 권한 제한
- 복구 API는 ADMIN 전용으로 제한
- 테스트용 예약 API는 dev/test profile 또는 관리자 API로 분리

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
미구현
```

대상:

- `POST /reservations/conditional/hold`
- `POST /reservations/pessimistic/hold`

구현 방향:

- 운영 기본 API는 Redis 기반 선점만 유지
- 비교용 API는 dev/test profile 전용 컨트롤러로 분리

### 6. 운영 DB 전환과 마이그레이션

상태:

```text
부분 구현
```

구현됨:

- local profile은 도커 MariaDB 사용 (`docker-compose.db.yml`)
- test profile은 H2 in-memory 유지 (도커 없이 테스트 실행)

남은 과제:

- prod profile은 운영 DB + `ddl-auto: validate`
- Flyway 또는 Liquibase 도입
- local profile의 `ddl-auto: create` 재검토 (앱 재시작마다 스키마가 재생성된다)

### 7. 프론트엔드 Toss SDK 연동 예시

상태:

```text
미구현
```

구현 후보:

- `/payments/toss/ready` 호출
- Toss 결제창 열기
- successUrl에서 `paymentKey`, `orderId`, `amount` 수신
- `/payments/toss/confirm` 호출
- 실패/취소 화면 처리

### 8. 승인된 결제가 hold 만료 재검사로 강제 취소되는 버그 (fix)

상태:

```text
수정 완료 (티어 H)
```

증상:

```text
사용자가 hold 만료(5분) 직전에 결제하면, Toss confirm 왕복이 경계를 넘길 때
이미 PG 승인(과금)된 결제가 예약 확정 단계에서 만료로 판정돼 강제 보상 취소/환불되고 좌석도 풀린다.
transient DB 락으로 finalizeApprovedPayment 재시도가 소진돼도 같은 보상 취소 경로로 빠진다.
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

별도 후속 과제:

```text
PG 승인 후 예약 확정이 transient DB 장애로 실패했을 때 즉시 보상 취소할지,
Payment APPROVED를 유지하고 recoverStuckApprovals로 확정을 재시도할지 정책을 별도로 결정한다.
이번 수정에서는 기존 보상 취소 정책을 변경하지 않는다.
```
