# Event Ticketing TODO

이 문서는 현재 이벤트 티켓팅 프로젝트를 기준으로 앞으로 추가할 기능 후보와 우선순위를 정리한다.

## 현재 구현된 범위

- 회원 가입, 로그인, 토큰 재발급, 로그아웃
- 회원 정보 수정, 회원 탈퇴
- 공연장 생성
- 공연장 좌석 단건/벌크 생성
- 이벤트 생성
- 이벤트 목록 조회 (페이징, 제목 검색)
- 이벤트 상세 조회
- 이벤트 회차 생성
- 이벤트 회차 목록 조회 (시작일 정렬, 종료된 회차 제외 옵션)
- 이벤트 회차 상세 조회
- 회차 생성 시 공연장 좌석 기반 회차 좌석 자동 생성
- 회차 좌석 목록 조회
- Redis 기반 좌석 선점
- 예약 목록 조회
- 예약 상세 조회
- 예약 확정
- 예약 취소
- 예약 만료
- Toss 테스트 결제 준비 API
- Toss 결제 승인 confirm 서버 검증/상태 전환
- 예약 취소
- 만료된 선점 예약을 처리하는 스케줄러
- k6 기반 좌석 선점 부하 테스트
- Prometheus + Grafana 로컬 모니터링 설정 (Docker 실행 검증 대기)

## 우선순위

### 1. 머지 후 전체 코드 검증 (완료 · 2026-06-18)

이번 머지에서 결제·예약·인증·문서가 함께 바뀌어, 다음 기능 전에 전체 흐름을 처음부터 점검했다. 머지(`5fb2d8b` Toss 결제 흐름)는 충돌 없이 통합됐고 컴파일·전체 테스트가 통과한다. 다만 결제·예약은 티어 H라 "테스트 통과"가 정합성을 보장하지 못해, 라인 단위 리뷰까지 했다.

검증한 범위:

```text
인증: 회원 가입/로그인/토큰 재발급/로그아웃
이벤트/회차/좌석 생성·조회
Redis 좌석 선점과 예약 HOLD 전환
예약 확정/취소/만료 상태 전이
Toss ready/confirm과 예약 RESERVED 전환, 확정 실패 시 보상 취소
조건부 업데이트/비관적 락 비교용 API가 테스트 목적에 맞게 남아 있는지
문서/curl 예시가 실제 API 경로·요청 형식과 맞는지
```

정상 동작이 확인된 흐름:

```text
confirm() 오케스트레이션 - confirm 자체는 비트랜잭션, 각 단계는 REQUIRES_NEW로 분리해 외부 PG 호출을 트랜잭션 밖에 둠
승인 후 예약 확정 실패 시 FULFILLMENT_FAILED 기록 -> Toss 보상 취소 -> CANCELED
confirmPaid 재시도는 TransientDataAccessException만 잡고 매 시도가 새 트랜잭션이라 유효
```

해결된 것:

```text
RESERVED(결제 완료) 예약 취소 시 환불 누락.
- 원인: ReservationService.cancel은 READY 결제만 정리하는데 Reservation.cancel이 RESERVED도 허용해, 좌석만 풀리고 환불이 누락됐다.
- 조치: cancel을 HOLD 전용으로 축소하고, 결제 후 취소는 refund 흐름으로 분리. REFUNDED(종단) 상태를 추가해 취소(CANCELED)와 환불(REFUNDED)을 구분한다.
- refund: POST /payments/toss/refund -> APPROVED 결제 CANCELING -> Toss 취소 -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE. 실패 시 CANCEL_FAILED. (docs/payment.md)
```

남은 리스크 (심각도 순):

```text
1. (H, 실연동 전 사람이 확인) Toss 응답 금액 필드 매핑 - confirm/cancel 공통.
   - PaymentConfirmResult/PaymentCancelResult는 amount 필드인데 Toss 응답은 totalAmount일 가능성이 크다.
   - 매핑 어노테이션이 없어 실연동 시 amount()가 null이면 validateGatewayResult가 실패한다.
   - 이때는 이미 Toss 과금이 끝난 뒤이고 CONFIRM_FAILED 경로에는 보상 취소가 없어 환불되지 않는다.
   - 현재는 secret-key가 비어 클라이언트가 먼저 막고 테스트는 mock이라 안 드러난다. 실 Toss 응답 JSON으로 필드명 확인 필요.

2. (H, 우선순위 5와 묶음) 결제-예약 단절 구간 복구 잡 부재 - 아래 4가지가 같은 뿌리.
   - 승인 후 confirmPaid 전 크래시: 결제 APPROVED, 예약 HOLD로 남고 스케줄러가 HOLD를 EXPIRED 처리.
   - Toss 취소 성공 후 로컬 마무리 실패/종료: 원격 환불은 됐는데 payment는 CANCELING 잔류, 실패 이력도 없음. 복구 스케줄러가 cancellationType 기준으로 재처리한다.
   - CANCEL_FAILED 재시도 경로 없음: startRefund가 APPROVED만 허용해 사용자 재요청으로 복구 불가.
   - 로컬 마무리 3회 실패: 트랜잭션 롤백으로 payment CANCELING이 남고, 다음 복구 실행에서 재시도한다.
   - 공통 필요: 장기 체류/불일치 감지, PG 상태 조회·멱등 재호출, 실패 이력, 운영 재처리 잡/API, 재시도 backoff.

3. (설계상 수용, 포트폴리오 설명 포인트) confirm 중 hold 만료 레이스.
   - startConfirm 커밋 후 락이 풀린 동안 만료 스케줄러가 HOLD를 EXPIRED 처리해 좌석을 풀 수 있다.
   - 이 경우 confirmPaid가 실패하고 보상 취소로 환불되므로 정합성은 지켜진다. 보상 취소가 왜 필요한지 설명하기 좋은 사례.

4. (사소, 정리 후보) cancelReadyPayments가 쿼리로 READY만 거른 뒤 if (status == READY)로 재검사 (ReservationService/ExpireScheduler 중복).
   ReservationService는 jakarta, PaymentService는 spring의 @Transactional 혼용. 동작 문제는 없으나 통일 권장.
```

실연동/실행으로 추가 검증 남은 것 (mock + H2 테스트만 통과한 상태):

```text
refund E2E - 실제 Toss 취소 API까지 호출: RESERVED refund -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE
환불 멱등성 - 동시/중복 refund가 startRefund(RESERVED 검증 + APPROVED 결제 락)에서 막히는지 동시 요청으로 확인
좌석 선점 성능 테스트 / 로컬 서버 curl 시나리오 / Redis 선점 키 만료
docs/payment.md의 환불/보상 취소 흐름을 현재 finalizeRefund/finalizeFulfillmentCompensation 구조와 맞게 유지
cancel 축소의 FE 영향 - RESERVED에 cancel을 호출하던 화면이 있으면 이제 거부됨. refund로 분기하도록 연동 확인
```

처리 순서는 우선순위 5(CANCEL_FAILED 재처리 스케줄러)와 함께 다룬다: CANCELING/CANCEL_FAILED 재처리 정책과 PG 멱등성 전략 결정 -> 환불 실패 이력·운영 재처리 구현 -> CANCELED+RESERVED 불일치 복구 잡 -> 동시/중복 요청·프로세스 종료 구간 통합 테스트.

### 2. Docker 설치 후 모니터링 실행 검증

이 프로젝트는 좌석 선점 동시성 처리와 k6 부하 테스트가 중요한 강점이다. Prometheus와 Grafana를 붙이면 부하 테스트 중 서버 상태를 수치와 대시보드로 확인할 수 있다.

현재 설정된 범위:

```text
Spring Boot Actuator
Micrometer Prometheus registry
Prometheus 설정
Grafana 대시보드
docker-compose.monitoring.yml
docs/monitoring.md
```

현재 프로젝트는 `server.servlet.context-path: /api`를 사용하므로 Prometheus 메트릭 엔드포인트는 아래처럼 노출된다.

```text
http://localhost:8080/api/actuator/prometheus
```

Docker Desktop 설치 후 Prometheus와 Grafana를 실제로 실행해 Spring Boot 앱을 scrape하고 대시보드가 정상 표시되는지 확인한다.

확인할 항목:

```text
Docker Desktop 설치 후 docker compose -f docker-compose.monitoring.yml up -d 실행
Prometheus target UP
Grafana datasource 연결
Grafana dashboard 자동 등록
k6 테스트 중 HTTP/JVM/Tomcat/HikariCP 지표 표시
```

확인 가능한 지표:

```text
API 요청 수
API 응답 시간
API 에러율
JVM 메모리 사용량
GC 횟수/시간
스레드 수
Tomcat 요청/스레드 상태
HikariCP DB 커넥션 상태
```

### 3. 관리자/사용자 권한 분리

현재는 로그인한 사용자라면 이벤트, 공연장, 좌석 생성 API를 호출할 수 있다. 실제 서비스 구조에서는 일반 사용자와 관리자 권한을 분리해야 한다.

권한 예시:

```text
USER:
- 이벤트/회차/좌석 조회
- 좌석 선점
- 예약 조회
- 예약 취소

ADMIN:
- 공연장 생성
- 공연장 좌석 생성
- 이벤트 생성
- 이벤트 회차 생성
```

주요 고려사항:

- `MemberRole` 또는 별도 권한 필드 추가
- JWT claim에 role 포함
- `SecurityConfig`에서 API별 권한 설정
- 테스트에서 관리자/사용자 접근 검증

### 4. Toss 테스트 결제 E2E 검증

서버 쪽 결제 준비/승인 API와 보상 흐름은 구현되어 있지만, 실제 Toss 테스트 결제창에서 받은 `paymentKey`, `orderId`, `amount`로 `/payments/toss/confirm`까지 호출하는 end-to-end 검증은 별도로 필요하다.

확인할 항목:

```text
POST /payments/toss/ready 응답의 clientKey/orderId/amount 확인
Toss 테스트 결제창에서 결제 성공
successUrl에서 받은 paymentKey/orderId/amount로 POST /payments/toss/confirm 호출
Payment 상태가 APPROVED로 전환되는지 확인
Reservation 상태가 RESERVED로 전환되는지 확인
ScheduleSeat 상태가 RESERVED로 전환되는지 확인
```

실패 케이스:

```text
amount 불일치
이미 만료된 HOLD 예약 결제 승인
Toss 승인 성공 후 내부 예약 확정 실패
보상 취소 실패 시 CANCEL_FAILED 및 payment_failure 기록
```

포트폴리오 설명 포인트:

- PG 승인이 성공해도 내부 예약 확정은 별도 실패 가능성이 있다.
- 그래서 결제 상태 저장을 짧은 별도 트랜잭션으로 남기고, 예약 확정 실패 시 보상 취소를 시도한다.
- `CANCEL_FAILED`는 운영자가 재처리해야 하는 상태로 남긴다.

### 5. 결제 흐름 후속 정리

현재 결제 도메인은 Toss 테스트 API 기준으로 준비/승인/예약 확정/보상 취소까지 구현되어 있다. 다음 단계는 결제 성공 이후 사용자 경험과 운영 재처리 흐름을 보강하는 것이다.

구현된 API:

```text
POST /payments/toss/ready
POST /payments/toss/confirm
```

남은 후보:

```text
CANCEL_FAILED 결제 재처리 스케줄러
결제 상세 조회 API
내 결제 목록 조회 API
결제 실패 이력 조회용 운영 API
프론트엔드 Toss SDK 연동 예시
```

상태 흐름:

```text
READY -> CONFIRMING -> APPROVED -> 예약 RESERVED
APPROVED -> FULFILLMENT_FAILED -> CANCELING -> CANCELED
APPROVED -> FULFILLMENT_FAILED -> CANCELING -> CANCEL_FAILED
CONFIRMING -> CONFIRM_FAILED
```

### 6. 테스트용 예약 API 분리

현재 조건부 업데이트 방식과 비관적 락 방식의 선점 API가 컨트롤러에 함께 노출되어 있다. 부하 테스트 비교용 API라면 운영 API와 분리하는 것이 좋다.

대상 API:

```text
POST /reservations/conditional/hold
POST /reservations/pessimistic/hold
```

정리 방향:

- dev/test profile에서만 활성화
- 별도 테스트 컨트롤러로 분리
- 운영 API에서는 Redis 기반 선점만 유지

### 7. 운영 DB 전환/마이그레이션

현재 local 설정은 학습과 빠른 검증을 우선해 H2 in-memory DB를 사용한다. 애플리케이션을 재시작하면 데이터가 사라지므로, 좌석 선점/결제 흐름을 가볍게 재현하기에는 편하지만 실제 운영 데이터 보존이나 배포 이력 관리는 검증하지 못한다.

개선 방향:

```text
local: H2 유지 또는 필요 시 MariaDB 프로필 분리
test: create-drop 유지
prod: MariaDB/PostgreSQL 등 운영 DB + validate
schema migration: Flyway 또는 Liquibase 도입
```

### 8. Git 브랜치 워크플로우 정리

회사 협업에서는 `main` 또는 `develop` 브랜치에 직접 작업하지 않고, 기능별 브랜치를 만들어 작업한 뒤 PR/MR로 병합하는 흐름을 사용한다. 이 프로젝트에서도 기능 단위 브랜치 흐름을 연습해두면 좋다.

기본 흐름:

```text
git switch main
git pull
git switch -c feature/reservation-cancel

작업

git status
git add .
git commit -m "feat: 예약 취소 API 추가"
git push origin feature/reservation-cancel
```

브랜치 이름 예시:

```text
feature/reservation-cancel
feature/event-query
fix/reservation-expire
refactor/auth-token
docs/api-docs
```

주요 고려사항:

- 작업 시작 전 기준 브랜치를 최신화한다.
- 기능 하나당 브랜치 하나를 사용한다.
- 커밋 후 원격 브랜치에 push하고 PR/MR을 만든다.
- 리뷰와 테스트가 끝난 뒤 기준 브랜치에 병합한다.
- 병합이 끝난 브랜치는 삭제한다.

### 9. 개발 환경 기준 문서 정리

현재 프로젝트는 Java 17을 기준으로 개발한다. Windows와 macOS를 오가며 개발하므로, 나중에 별도 문서나 README 업데이트로 개발 환경 기준을 정리한다.

정리할 항목:

```text
Java 17 기준
Gradle toolchain 설정
Windows/macOS 실행 명령 차이
IntelliJ Community 기준 API 테스트 방법
Redis 실행 방법
Docker 모니터링 실행 방법
```

## 추천 진행 순서

```text
1. 머지 후 전체 코드 검증
2. Docker 설치 후 모니터링 실행 검증
3. 관리자/사용자 권한 분리
4. Toss 테스트 결제 E2E 검증
5. 결제 흐름 후속 정리
6. 테스트용 예약 API 분리
7. 운영 DB 전환/마이그레이션
8. Git 브랜치 워크플로우 정리
9. 개발 환경 기준 문서 정리
```

## 판단 근거

이벤트/회차 조회와 Prometheus + Grafana 모니터링 설정까지 완료되어 사용자가 공연을 선택하는 입구와 부하 테스트 중 서버 상태를 보는 기반이 갖춰졌다. 다만 이번 머지에서 결제, 예약, 인증, 문서가 함께 바뀌었으므로 Docker와 Toss E2E 검증으로 넘어가기 전에 전체 코드 흐름을 먼저 점검한다. 이후 Docker 설치 후 실제 Prometheus scrape와 Grafana 대시보드 표시를 확인하고, Toss 테스트 결제 E2E 검증으로 결제 준비부터 예약 확정까지의 전체 흐름을 확인한다. 이후 권한 분리와 테스트 API 정리로 운영 품질을 높이고, 운영 DB 전환/마이그레이션으로 서비스 완성도를 높인다. Git 브랜치 워크플로우는 기능 자체는 아니지만 회사 협업을 위해 따로 정리하고 연습할 항목으로 둔다.
예약 취소와 Toss 테스트 결제 서버 흐름은 우선 반영했다. 이후 결제 패키지를 `gateway`와 `client`로 정리했고, Toss 승인 성공 후 예약 확정이 실패하는 경우를 대비해 보상 취소 흐름을 추가했다. 결제 상태는 현재 상태 판단용으로 확장했고, 상세 실패 원인은 `payment_failure` 테이블에 남긴다. 화면 작업을 시작하면 Toss SDK로 결제창을 열고, successUrl에서 받은 `paymentKey`, `orderId`, `amount`를 `/payments/toss/confirm`에 전달해 실제 테스트 승인까지 검증한다. 결제 취소 실패 건은 `CANCEL_FAILED`와 실패 이력으로 남기므로, 다음 결제 작업은 해당 건을 재처리하는 스케줄러가 자연스럽다. Prometheus + Grafana 모니터링은 좌석 선점 동시성 처리와 k6 부하 테스트 결과를 더 설득력 있게 보여준다.

## 후속 과제 (보류)

### CANCEL_FAILED 자동 복구 (중요, 보류)

현재 복구 스케줄러(`PaymentRecoveryService`)는 `CANCELING`에 멈춘 결제만 자동으로 마무리한다. PG 취소 호출 자체가 실패해 `CANCEL_FAILED`로 남는 건(환불 경로, `cancelAfterFulfillmentFailed` 경로)은 자동 재처리 대상이 아니다.

- **현재 결정**: `CANCEL_FAILED`는 반복적인 PG 실패를 의미하므로 자동 재시도하지 않고 수동 운영 처리 영역으로 둔다. (AGENTS.md "보류된 결정" 등재)
- **왜 중요한가**: 고객이 환불을 요청했고 돈이 PG에 잡혀 있을 수 있는 상태라 결제 정합성·고객 영향이 큰 H 영역이다. 지금은 발생 빈도가 낮고 mock 단계라 보류하지만, 실연동 후에는 반드시 다뤄야 한다.
- **다시 볼 시점**: Toss 실연동 또는 결제 후속 정리 단계.
- **그때 검토할 것**: `CANCEL_FAILED` 재구동(재시도 횟수 상한 + 백오프), `payment_failure` 이력과 연계한 운영 알림/대시보드, 일정 횟수 초과 시 사람 개입 큐로 분리.
