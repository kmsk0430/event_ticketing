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

### 문서/관측

- k6 좌석 선점 부하 테스트 스크립트
- Prometheus + Grafana 로컬 모니터링 설정
- 프론트엔드 연동용 REST Docs 생성

## 구현 필요

### 1. `CANCEL_FAILED` 재처리 정책과 구현

상태:

```text
의도적으로 보류, 미구현
```

현재 결정:

```text
CANCEL_FAILED는 PG 취소 호출 자체가 실패한 상태라 자동 재시도하지 않는다.
수동 운영 처리 영역으로 두고, Toss 실연동 이후 정책을 정한다.
```

구현 후보:

- 재시도 횟수 상한
- backoff
- Toss 취소 멱등성 검증
- 이미 취소된 결제 응답 처리
- 일정 횟수 초과 시 사람 개입 큐로 분리
- `payment_failure.retryCount` 갱신

### 2. 복구 실패 관측성 보강

상태:

```text
부분 구현
```

현재 구현:

- `CANCELING` 복구 실패는 로그와 배치 결과 카운트로 확인 가능
- 일반 결제 실패는 `payment_failure`에 저장

구현 필요:

- 복구 실패도 `payment_failure`에 기록
- 장기 체류 `CANCELING`/`APPROVED` 결제 조회 API
- 운영자가 볼 수 있는 실패 이력 조회 API
- 반복 실패 알림 또는 수동 처리 대상 표시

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
미구현
```

구현 후보:

- local H2 유지 또는 MariaDB/PostgreSQL profile 추가
- prod profile은 운영 DB + `ddl-auto: validate`
- Flyway 또는 Liquibase 도입
- 기존 H2 테스트는 `test` profile에서 유지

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

### 8. 결제 수단/카드 정보 저장 설계

상태:

```text
설계 보류, 미구현
```

현재 구현:

- 결제 승인 결과에서 결제 식별자와 금액 검증 중심으로 처리
- 사용자가 어떤 수단으로 결제했는지 응답/저장 모델에는 아직 반영하지 않음

검토 필요:

- Toss `method` 저장 (`카드`, `간편결제`, `계좌이체` 등)
- 카드 결제 시 발급사 기준 카드사 표시 (`issuerCode`, 예: 현대카드, KB국민카드)
- 매입사(`acquirerCode`)까지 저장할지 여부
- 카드 종류 (`신용`, `체크`, `기프트` 등)
- 마스킹 카드번호, 할부 개월, 영수증 URL, 승인 시각 저장 여부
- PG 원본 코드와 화면 표시용 이름을 함께 저장할지, 응답 시 매핑할지 결정
- 간편결제의 경우 `easyPay.provider`를 별도 표시할지 결정
