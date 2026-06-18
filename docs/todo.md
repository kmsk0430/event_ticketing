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

### 1. 머지 후 전체 코드 검증

이번 머지에서 결제, 예약, 인증, 문서가 함께 바뀌었으므로 다음 기능을 추가하기 전에 현재 코드가 의도대로 맞물리는지 처음부터 확인한다. 단순히 테스트가 통과하는지만 보지 않고, 예약 상태 전이와 결제 보상 흐름처럼 포트폴리오에서 설명해야 하는 핵심 흐름을 같이 점검한다.

확인할 항목:

```text
회원 가입/로그인/토큰 재발급/로그아웃 인증 흐름
이벤트/회차/좌석 생성과 조회 흐름
Redis 기반 좌석 선점과 예약 HOLD 상태 전환
예약 확정/취소/만료 상태 전이
Toss 결제 ready/confirm과 예약 RESERVED 전환
결제 승인 후 내부 예약 확정 실패 시 보상 취소 흐름
조건부 업데이트/비관적 락 비교용 API가 테스트 목적에 맞게 남아 있는지
문서와 curl 예시가 실제 API 경로/요청 형식과 맞는지
```

실행 검증:

```text
전체 테스트 실행
좌석 선점 성능 테스트 실행
로컬 서버 실행 후 주요 curl 시나리오 확인
Redis 실행 상태와 선점 키 만료 동작 확인
```

검증 후 정리할 내용:

```text
현재 정상 동작하는 범위
테스트는 통과하지만 실제 실행 검증이 더 필요한 범위
결제/예약/동시성에서 남은 리스크
문서와 실제 코드가 다른 부분
다음 수정 우선순위
```

#### 검증 결과 (2026-06-18)

머지(`5fb2d8b` Toss 결제 흐름)는 충돌 마커 없이 깨끗하게 통합됐고, 컴파일과 전체 테스트가 통과한다. 다만 결제·예약은 티어 H라 "테스트 통과"가 정합성을 보장하지 못하므로, 라인 단위 리뷰에서 확인한 정상 범위와 남은 리스크를 아래에 남긴다.

정상 동작이 확인된 흐름:

```text
confirm() 오케스트레이션 - confirm 자체는 비트랜잭션, 각 단계는 REQUIRES_NEW로 분리해 외부 PG 호출을 트랜잭션 밖에 둠
승인 후 예약 확정 실패 시 FULFILLMENT_FAILED 기록 -> Toss 보상 취소 -> CANCELED (보상 트랜잭션)
confirmPaid 재시도는 TransientDataAccessException만 잡고 매 시도가 새 트랜잭션이라 재시도가 유효
```

남은 리스크 (심각도 순):

```text
1. (해결됨) RESERVED(결제 완료) 예약을 취소하면 환불이 안 되던 문제.
   - 원인: ReservationService.cancel은 READY 결제만 정리하는데 Reservation.cancel이 RESERVED도 허용해, 좌석만 풀리고 환불이 누락됐다.
   - 조치: cancel을 HOLD 전용으로 축소(별도 커밋)하고, 결제 후 취소는 refund 흐름으로 분리했다.
   - refund: POST /payments/toss/refund -> APPROVED 결제 CANCELING -> Toss 취소 -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE. 실패 시 CANCEL_FAILED.
   - 새 상태 REFUNDED(종단)를 추가해 취소(CANCELED)와 환불(REFUNDED)을 구분한다. 자세한 흐름은 docs/payment.md 참고.

2. (실연동 전 확인) Toss confirm 응답 필드 매핑 의심.
   - PaymentConfirmResult는 amount 필드인데 Toss 승인 응답의 금액 필드는 totalAmount일 가능성이 크다.
   - 매핑 어노테이션이 없어 실연동 시 result.amount()가 null이 되면 validateGatewayResult가 실패한다.
   - 이때는 이미 Toss 승인(과금)이 끝난 뒤이고 CONFIRM_FAILED 경로에는 보상 취소가 없어 환불되지 않는다.
   - 현재는 secret-key가 비어 클라이언트가 먼저 막고 테스트는 mock이라 드러나지 않는다. 실 Toss 응답 JSON으로 필드명 확인 필요.

3. (운영 복구) 승인과 예약 확정 사이 크래시에 대한 복구 잡이 없다.
   - markApproved 커밋 후 confirmPaid 전에 죽으면 결제 APPROVED, 예약 HOLD로 남고 이후 스케줄러가 HOLD를 EXPIRED 처리한다.
   - payment_failure에 이력은 쌓이지만 재처리하는 잡이 없다. (CANCEL_FAILED 재처리 스케줄러와 함께 다룰 후보)

4. (설계상 수용, 설명 포인트) confirm 중 hold 만료 레이스.
   - startConfirm 커밋 후 락이 풀린 동안 만료 스케줄러가 HOLD를 EXPIRED 처리하고 좌석을 풀 수 있다.
   - 이 경우 confirmPaid가 실패하고 보상 취소로 환불되므로 정합성은 지켜진다. 보상 취소가 왜 필요한지 설명하기 좋은 사례.

5. (사소) 정리 후보.
   - cancelReadyPayments가 쿼리로 이미 READY만 거른 뒤 if (status == READY)로 다시 검사 (ReservationService, ExpireScheduler 동일, 중복).
   - ReservationService는 jakarta, PaymentService는 spring의 @Transactional을 혼용. 동작엔 문제없으나 컨벤션 통일 권장.
```

다음 수정 우선순위 제안:

```text
1번(RESERVED 취소 환불)은 cancel HOLD 전용 축소 + refund 흐름 분리로 해결됨.
2번(Toss 응답 매핑)은 돈이 걸린 문제라 실연동 전 사람이 매핑을 검증한다. (confirm/cancel 응답 공통)
3번은 5. 결제 흐름 후속 정리의 CANCEL_FAILED 재처리 스케줄러와 함께 묶는다. refund의 좌석 미반환 잔여 케이스도 같이 다룬다.
```

#### 환불(refund) 구현 후 검증 필요 (2026-06-18)

오늘 cancel을 HOLD 전용으로 축소하고 결제 후 취소를 refund 흐름으로 분리했다. 단위/통합 테스트(mock + H2)는 통과하지만, 결제·동시성·외부 연동이라 아래는 실행/실연동으로 추가 검증이 필요하다.

```text
1. refund E2E 미검증 - 실제 Toss 취소 API까지 호출하는 end-to-end는 안 됨. (현재 mock 게이트웨이만 검증)
   확인: RESERVED 예약 refund -> Toss 취소 성공 -> 결제 CANCELED + 예약 REFUNDED + 좌석 AVAILABLE
2. Toss 취소 응답(PaymentCancelResult) 필드 매핑 - 위 2번 리스크와 동일. cancel 응답도 amount 필드라 실 Toss 응답과 맞는지 확인 필요.
3. (H, 우선 보완) Toss 취소 성공 후 markCanceled 실패/프로세스 종료 구간.
   - 원격 환불은 성공했지만 로컬 payment는 CANCELING에 멈추고 실패 이력도 남지 않는다.
   - 현재 startRefund는 APPROVED만 조회하므로 같은 API 재요청도 불가능하다.
   - 필요: CANCELING 장기 체류 감지, PG 상태 조회/멱등 재호출, 실패 이력 및 운영 복구 경로.
4. (H, 우선 보완) CANCEL_FAILED 환불 재시도 경로 부재.
   - PG 취소 실패 시 CANCEL_FAILED를 남기지만 startRefund는 APPROVED만 허용해 사용자 재요청으로 복구할 수 없다.
   - 필요: CANCEL_FAILED 전용 재처리 잡/운영 API, 재시도 횟수와 backoff, PG 결과 멱등성 확인.
5. (H, 우선 보완) payment CANCELED 후 예약/좌석 반영 실패.
   - markRefunded가 3회 재시도 후에도 실패하면 payment CANCELED + reservation RESERVED + seat RESERVED로 남는다.
   - 환불은 됐지만 재고가 미반환되며, 이 실패도 payment_failure에 기록되지 않는다.
   - 필요: CANCELED + RESERVED 불일치 감지/재처리, 예약 환불 실패 이력, 좌석 반환 멱등성.
6. 환불 멱등성 - 동시/중복 refund 요청이 startRefund(RESERVED 검증, APPROVED 결제 락)에서 실제로 막혀 중복 환불이 안 되는지 동시 요청으로 확인.
7. 문서/구현 일치 - docs/payment.md의 finishRefund 표현은 실제로 분리된 markCanceled, markRefunded 트랜잭션 구조로 수정.
8. cancel 축소의 클라이언트 영향 - 기존에 RESERVED 예약에 cancel을 호출하던 화면/클라이언트가 있으면 이제 거부된다. refund로 분기하도록 FE 연동 확인.
```

권장 처리 순서:

```text
1. CANCELING/CANCEL_FAILED 재처리 정책과 PG 멱등성 전략 결정
2. 환불 실패 이력과 운영 재처리 구현
3. payment CANCELED + reservation RESERVED 불일치 복구 잡 구현
4. 동시/중복 요청과 프로세스 종료 구간 통합 테스트
```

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
