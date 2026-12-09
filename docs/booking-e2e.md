# 전체 예매 흐름 E2E 검증

이 문서는 전체 예매 흐름의 자동 통합 E2E 구성과 2026-09-03 실행 결과, 실제 Toss Payments
테스트 환경까지 연결하는 검증 절차를 한곳에 정리한다.

결제 정책과 상태 전이의 상세 근거는 `docs/payment.md`, 프로젝트 전체 수동 검증 항목은
`docs/manual-verification.md`를 따른다.

## 1. 검증 범위

전체 흐름은 다음 두 단계로 나눈다.

| 구분 | 실제 사용 대상 | PG 경계 | 반복 실행 | 현재 상태 |
|---|---|---|---|---|
| 자동 통합 E2E | Chromium, Next.js, Spring Boot, MariaDB, Redis | `e2e` 프로필 PG 대역 | 가능 | 완료 |
| Toss 테스트 실연동 | Chromium, Next.js, Spring Boot, MariaDB, Redis, Toss 테스트 환경 | 실제 Toss 결제위젯·승인·취소 API | 사용자 결제 인증 필요 | 실행 가능, 미실행 |

자동 통합 E2E도 API나 DB를 가짜로 만들지 않는다. 로그인, 상품 조회, 좌석 선점, 예약과 결제
상태 전이, 원장 기록, 환불은 실제 애플리케이션 코드를 통과한다. 외부 Toss 네트워크 호출만
`E2ePaymentGateway`로 교체한다.

## 2. 자동 통합 E2E 구조

```text
Playwright Chromium (http://localhost:3101)
          |
          | 실제 HTTP 요청, MSW 비활성화
          v
Spring Boot local,e2e (http://localhost:8180/api)
          |
          +--> MariaDB : 회원·로그인 세션·상품·예약·결제·원장
          +--> Redis   : 로그아웃·탈퇴 차단·좌석 HOLD
          +--> E2ePaymentGateway : Toss 외부 호출만 대체
```

Playwright는 프론트와 백엔드를 전용 포트로 함께 실행한다. 테스트는 실제 로컬 데이터를 공유하므로
좌석 경합을 피하고 실행 순서를 결정적으로 유지하기 위해 worker를 하나만 사용한다.

실행 명령:

```bash
cd event_ticketing_frontend
npm run test:e2e
```

사전 조건:

- `event-ticketing-mariadb`, `event-ticketing-redis` 컨테이너가 실행 중이어야 한다.
- 로컬 DB에 고정 계정 `local_user` / `1111`과 조회 가능한 이벤트·회차·좌석이 있어야 한다.
- 프론트엔드와 백엔드 저장소가 현재와 같이 같은 상위 디렉터리에 있어야 한다.

## 3. 자동화한 사용자 흐름

### 인증

```text
비로그인 상태로 /me/reservations 접근
  -> /login?next=/me/reservations 이동
  -> local_user 로그인
  -> 원래 내 예약 화면 복귀
```

### 결제 전 예약 취소

```text
이벤트 목록 -> 이벤트 상세 -> 회차·AVAILABLE 좌석 선택
  -> POST /reservations/hold
  -> Redis HOLD + Reservation HOLD
  -> checkout 이동
  -> 내 예약에서 취소
  -> Reservation CANCELED + Redis HOLD 해제
```

### 결제 승인과 환불

```text
좌석 선점
  -> POST /payments/toss/ready
  -> Payment READY
  -> Toss success URL 형식으로 콜백 진입
  -> POST /payments/toss/confirm
  -> E2E PG 승인
  -> Payment APPROVED
  -> Reservation RESERVED + ScheduleSeat RESERVED + Redis HOLD 해제
  -> 내 예약·내 결제 화면 확인
  -> POST /payments/toss/refund
  -> E2E PG 취소
  -> Payment CANCELED + Reservation REFUNDED + ScheduleSeat AVAILABLE
```

### 실패 경계

- 서로 다른 두 브라우저가 같은 좌석을 선택한 뒤 순서대로 선점한다.
- 첫 요청만 성공하고 두 번째 요청은 `409`와 최신 좌석 상태 안내를 표시하는지 확인한다.
- Toss success URL에서 필수 `orderId`가 빠지면 승인 API를 호출하지 않고 오류를 표시하는지 확인한다.

## 4. 2026-09-03 실행 결과

### 테스트 결과

| 검증 | 결과 |
|---|---|
| Playwright 전체 통합 E2E | 6개 통과 |
| 프론트엔드 Vitest | 19개 파일, 55개 테스트 통과 |
| 프론트엔드 TypeScript 검사 | 통과 |
| 프론트엔드 ESLint | 통과 |
| 변경 E2E 파일 Prettier 검사 | 통과 |
| 백엔드 Gradle 전체 테스트 | 통과 |
| `git diff --check` | 프론트·백엔드 모두 통과 |

Playwright에서 통과한 시나리오:

1. 프로젝트 홈 표시
2. 보호 화면 로그인과 원래 경로 복귀
3. 동일 좌석 선점 경합의 `409` 처리
4. 잘못된 결제 성공 콜백의 confirm 차단
5. 좌석 선점 후 HOLD 예약 취소
6. 좌석 선점부터 결제 승인, 예약 확정, 환불까지의 전체 흐름

### 실제 저장소 대조

브라우저 테스트가 끝난 뒤 MariaDB에서 최근 실행 건을 직접 조회했다.

```text
reservation 6 : REFUNDED
payment 3     : CANCELED, 90,000원
reservation 5 : CANCELED (결제 전 취소)
reservation 4 : HOLD (동일 좌석 경합의 승자)
```

경합 승자의 좌석에는 Redis HOLD 키가 존재했고, 조회 시점 TTL은 214초였다. 테스트 데이터는
사용자가 결과를 다시 확인할 수 있도록 삭제하지 않았다. HOLD 키는 설정된 만료 시간 이후 자동으로
사라지고 예약 만료 처리는 백엔드 스케줄러가 담당한다.

## 5. 실제 Toss 테스트 환경 연결

실제 Toss 테스트 연동도 가능하다. 이 경우 `e2e` PG 대역을 사용하지 않고 일반 `local` 프로필의
`TossPaymentClient`가 Toss 테스트 승인·조회·취소 API를 호출한다.

Toss 테스트 키는 `test_gck_...` 클라이언트 키와 같은 세트의 `test_gsk_...` 시크릿 키를 사용한다.
테스트 환경의 승인은 가상 처리되므로 실제 결제수단에서 금액이 차감되지 않는다. 시크릿 키는
브라우저나 로그에 노출하지 않고 백엔드 설정으로만 주입한다.

### 실행 흐름

```text
1. MariaDB·Redis 실행
2. Spring Boot를 local 프로필로 실행
3. Next.js에서 API mocking을 disabled로 실행
4. local_user 로그인
5. 이벤트·회차·좌석 선택 후 선점
6. checkout에서 결제 준비
7. 실제 Toss 결제위젯 열기
8. 사용자가 테스트 결제수단 선택·인증
9. Toss가 successUrl로 paymentKey·orderId·amount를 전달
10. 프론트가 실제 백엔드 confirm 호출
11. 백엔드가 Toss 승인 API 호출 후 예약·좌석 확정
12. 화면, 백엔드 로그, MariaDB, Redis, Toss 테스트 내역 대조
13. 내 결제에서 환불 요청
14. 실제 Toss 취소 API와 로컬 환불 상태 대조
```

### 실행 주체

| 단계 | 담당 |
|---|---|
| 컨테이너·애플리케이션 상태 확인과 실행 | Codex |
| 로그인부터 Toss 결제창 진입까지 브라우저 조작 | Codex |
| Toss 결제수단 선택과 결제 인증 | 사용자 |
| success redirect 이후 승인·상태 대조 | Codex |
| 환불 실행과 Toss·DB·Redis 최종 상태 대조 | Codex |

### 확인해야 할 최종 상태

정상 승인 직후:

| 대상 | 기대 상태 |
|---|---|
| Toss 결제 | `DONE` |
| 로컬 결제 | `APPROVED` |
| 예약 | `RESERVED` |
| 회차 좌석 | `RESERVED` |
| Redis 좌석 HOLD | 없음 |
| 승인 원장 | 1건 |

환불 직후:

| 대상 | 기대 상태 |
|---|---|
| Toss 결제 | `CANCELED` |
| 로컬 결제 | `CANCELED` |
| 예약 | `REFUNDED` |
| 회차 좌석 | `AVAILABLE` |
| 환불 원장 | 1건 |

## 6. 사용자 개입과 남은 한계

실제 Toss 결제창은 외부 서비스이고 결제수단 선택·인증을 요구하므로 현재 자동 E2E에 넣지 않는다.
사용자가 결제창에서 한 번 인증하면 success redirect 이후의 승인, 예약 확정, 환불과 저장소 대조는
이어갈 수 있다.

현재 자동 E2E가 보장하지 않는 항목:

- 실제 Toss 결제위젯 렌더링과 결제수단별 인증 UX
- 외부 결제창을 거친 뒤 refresh cookie 기반 세션 복구
- Toss 네트워크 timeout·5xx와 결과 불명확 상황의 브라우저 E2E
- confirm `202 Accepted` 이후 예약 확정 폴링의 실제 장애 주입 E2E

이 항목들은 기존 서비스·단위 테스트와 복구 테스트로 상태 전이를 검증하고 있지만, 실제 Toss 테스트
환경을 통한 정상 결제·환불은 사용자 인증을 포함한 일회성 수동 검증으로 별도 수행해야 한다.
