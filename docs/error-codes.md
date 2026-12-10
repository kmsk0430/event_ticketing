# 오류 코드

API 오류 응답은 `{ code, status, message, detail, data: null }` 형태다.

- `code`: `ErrorCode` 이름. 클라이언트는 이 값으로 분기한다.
- `status`: 본문은 HTTP 상태 이름(`NOT_FOUND` 등)을 반환한다. 프론트의 상태 판단은 실제 HTTP 응답 번호(404 등)를 사용한다.
- `message`: 사용자에게 그대로 보여 줄 **한글 문구**. "무엇이 안 됐는지"와 "다음에 무엇을 하면 되는지"를 담는다.
- `detail`: 영어 진단 문장. 예외 메시지가 코드 문구와 다를 때만 실린다. 관리자 화면은 `message`와 `detail`을 함께 보여 주고, 사용자 화면은 `detail`을 쓰지 않는다. 500은 내부 정보를 싣지 않아 `detail`이 없다.

프론트 매퍼는 `event_ticketing_frontend/src/shared/api/error-message.ts`(`getErrorMessage`, `getAdminErrorMessage`).

원본은 `global/response/ErrorCode.java`다. 도메인 코드가 필요한 곳은 `BusinessException(ErrorCode)`를 던진다. 코드 이름은 프론트 매핑과 계약이므로 바꾸지 않고, 필요하면 새 코드를 추가한다.

## 설계 메모

- 이전에는 `IllegalStateException`이면 전부 409, `IllegalArgumentException`이면 전부 400으로 내려가고 프론트가 영어 메시지를 그대로 노출하거나 메시지 문자열을 매칭했다. 409 하나에 "좌석 이미 선점", "선점 만료", "PG 응답 불일치"가 섞여 화면이 다음 행동을 안내할 수 없었다.
- 요청 형식·조건 오류는 400, 대상 없음·본인 소유가 아닌 대상·공개되지 않는 상품은 404, 현재 상태와 충돌하는 작업은 409로 구분한다. 생성 요청의 참조 대상도 실제로 없으면 404다. 다른 회차의 좌석을 선택한 경우는 `SCHEDULE_SEAT_MISMATCH`(400)로 구분한다.
- `REFUNDABLE_PAYMENT_NOT_FOUND`는 예약의 현재 상태에 맞는 환불 대상 결제가 없다는 의미이므로 409를 유지한다.
- 만료 스케줄러 실행 전의 HOLD 시각 만료와 실행 후 EXPIRED 상태는 모두 `RESERVATION_HOLD_EXPIRED`로 응답한다. PAYMENT_PENDING·RESERVED·CANCELED·REFUNDED는 `RESERVATION_NOT_PAYABLE`로 구분해 재선택 대상으로 오인하지 않는다.
- 프론트의 좌석 최신화는 `SCHEDULE_SEAT_NOT_AVAILABLE` 코드에만 적용한다. 결제 준비의 `RESERVATION_HOLD_EXPIRED`에는 재선택 링크를 제공한다. 401 토큰 재발급 같은 공통 처리는 HTTP 상태를 사용하며, 알 수 없는 오류는 상태별 문구 또는 일반 안내로 처리한다.
- 아직 코드로 옮기지 않은 예외(PG 클라이언트 설정 오류, 복구 내부 불변식 등)는 `CONFLICT`/`INVALID_REQUEST`로 내려가며 그때 예외 메시지가 `detail`에 실린다. 프론트는 HTTP 상태 기준 기본 문구를 쓴다.
- 관리자 서비스도 코드로 옮겼다. 영어 진단 문장은 `detail`로 함께 내려가 관리자 화면에 "한글 문구 (영어 진단)"으로 보인다.
- 인증 실패는 `AuthException(ErrorCode)`로 `LOGIN_FAILED`·`INVALID_ACCESS_TOKEN`·`INVALID_REFRESH_TOKEN`을 구분한다. 시큐리티 필터 단계의 401/403은 `UNAUTHORIZED`/`FORBIDDEN`이다.

## 코드 목록

| code | HTTP | 의미 | 프론트 안내 방향 |
|---|---|---|---|
| `INVALID_REQUEST` | 400 | 검증 실패·도메인 코드 없는 인자 오류 | 입력값 확인 |
| `UNAUTHORIZED` | 401 | 인증 실패·토큰 없음/만료, 로그아웃·탈퇴·세션 폐기로 세션 행이 없는 액세스 토큰 | 다시 로그인(프론트는 재발급 먼저 시도) |
| `FORBIDDEN` | 403 | 권한 없음 | 권한 안내 |
| `NOT_FOUND` | 404 | 리소스 없음(라우팅 수준) | 목록으로 이동 |
| `METHOD_NOT_ALLOWED` | 405 | 지원하지 않는 HTTP 메서드(이전에는 500으로 나갔다) | 클라이언트 버그 |
| `CONFLICT` | 409 | 도메인 코드 없는 상태 오류 | 새로고침 후 재확인 |
| `CONCURRENT_UPDATE` | 409 | 같은 예약을 두 요청이 동시에 건드려 행 락 대기 초과·교착 | 잠시 후 재시도 |
| `INTERNAL_ERROR` | 500 | 처리되지 않은 예외 | 잠시 후 재시도 |
| `EVENT_NOT_FOUND` `EVENT_SCHEDULE_NOT_FOUND` `SCHEDULE_SEAT_NOT_FOUND` `RESERVATION_NOT_FOUND` `PAYMENT_NOT_FOUND` `MEMBER_NOT_FOUND` | 404 | 조회 대상 없음(비활성 상품 포함) | 대상별 안내 |
| `SCHEDULE_SEAT_MISMATCH` | 400 | 존재하는 좌석이 요청한 회차에 속하지 않음 | 좌석 다시 선택 |
| `INVALID_SEAT_SELECTION` | 400 | 좌석 0석·중복·11석 이상·두 필드 동시 전송 | 좌석 다시 선택 |
| `EVENT_SCHEDULE_CLOSED` | 409 | 공연이 시작된 회차의 좌석 조회·선점·결제 준비(환불 마감과 같은 기준) | 다른 회차 안내 |
| `SCHEDULE_SEAT_NOT_AVAILABLE` | 409 | 좌석이 이미 HOLD/RESERVED(Redis 또는 DB 조건부 UPDATE 실패) | 좌석 상태 새로고침 |
| `RESERVATION_HOLD_EXPIRED` | 409 | 선점 5분 만료 후 결제 준비(HOLD 시각 만료·EXPIRED 상태 모두) | 좌석 다시 선택 |
| `RESERVATION_NOT_PAYABLE` | 409 | HOLD가 아닌 예약의 결제 준비 | 내 예약에서 상태 확인 |
| `RESERVATION_NOT_CANCELABLE` | 409 | HOLD가 아닌 예약의 취소 | 내 예약 새로고침 |
| `RESERVATION_NOT_REFUNDABLE` | 409 | RESERVED가 아닌 예약의 환불 | 내 결제 새로고침 |
| `RESERVATION_STATE_INVALID` | 409 | 그 외 예약 상태 전이 위반(확정·만료·실패 보상) | 내 예약에서 상태 확인 |
| `PAYMENT_ALREADY_EXISTS` | 409 | 같은 예약에 CONFIRMING/APPROVED 결제 존재 | 내 결제에서 상태 확인 |
| `PAYMENT_READY_MISMATCH` | 409 | 기존 READY 결제가 회원·금액과 불일치 | 내 결제에서 상태 확인 |
| `PAYMENT_AMOUNT_MISMATCH` | 400 | 승인 요청 금액 ≠ 주문 금액 | 승인 안 됨 안내 |
| `PAYMENT_KEY_MISMATCH` | 400 | 재승인 요청의 paymentKey 불일치 | 내 결제에서 상태 확인 |
| `PAYMENT_NOT_CONFIRMABLE` | 409 | READY/CONFIRMING/APPROVED 외 상태의 승인, 예약이 PAYMENT_PENDING 아님 | 재결제 금지, 상태 확인 |
| `PAYMENT_CONFIRM_MISMATCH` | 409 | PG 승인 응답의 key·orderId·amount 불일치 | 재결제 금지, 자동 점검 안내 |
| `PAYMENT_LOOKUP_MISMATCH` | 409 | PG 조회 응답 불일치(승인 재확인·취소 후 조회) | 자동 점검 안내 |
| `PAYMENT_GATEWAY_NOT_APPROVED` | 409 | PG 조회 결과가 승인 아님 | 승인 안 됨 안내 |
| `PAYMENT_STATE_INVALID` | 409 | 그 외 결제 상태 전이 위반 | 내 결제에서 상태 확인 |
| `REFUNDABLE_PAYMENT_NOT_FOUND` | 409 | 환불 대상 APPROVED/CANCEL_FAILED 결제 없음 | 내 결제 새로고침 |
| `REFUND_NOT_ALLOWED_AFTER_START` | 409 | 회차 시작 이후 환불 | 환불 불가 안내 |
| `REFUND_REQUIRES_MANUAL_REVIEW` | 409 | CANCEL_FAILED 환불 재요청 | 고객센터 안내 |
| `PAYMENT_NOT_USER_REFUND` | 409 | 사용자 환불 아닌 취소 건의 환불 마무리 | 상태 확인 |
| `PAYMENT_CANCEL_MISMATCH` | 409 | PG 취소 응답 불일치 또는 부분 취소 | 자동 점검 안내 |
| `LOGIN_ID_ALREADY_EXISTS` | 409 | 회원가입 아이디 중복 | 다른 아이디 안내 |
| `LOGIN_FAILED` | 401 | 아이디 또는 비밀번호 불일치 | 입력 확인 |
| `INVALID_ACCESS_TOKEN` | 401 | 액세스 토큰 없음·형식 오류·만료 | 재로그인(프론트는 재발급 먼저 시도) |
| `INVALID_REFRESH_TOKEN` | 401 | 리프레시 토큰 없음·만료·위조, 로그아웃·탈퇴로 세션 없음, 이미 교체된 토큰 재사용(해당 기기 세션 폐기) | 재로그인 |
| `VENUE_NOT_FOUND` `VENUE_SEAT_NOT_FOUND` `ADMIN_MEMBER_NOT_FOUND` `SCHEDULE_SEAT_SECTION_NOT_FOUND` | 404 | 관리자 조회 대상 없음 | 목록 새로고침 |
| `VENUE_SEAT_ALREADY_EXISTS` `SCHEDULE_SEAT_ALREADY_EXISTS` | 409 | 좌석 중복 생성 | 기존 좌석 확인 |
| `VENUE_INACTIVE` `VENUE_HAS_ACTIVE_EVENTS` `EVENT_INACTIVE` `EVENT_HAS_RESERVATIONS` `EVENT_VENUE_LOCKED` `SCHEDULE_SEAT_PRICE_LOCKED` | 409 | 관리자 상태 규칙 위반 | `detail`로 원인 확인 |
| `ADMIN_PERMISSION_NOT_ALLOWED` | 409 | ADMIN 외 권한 변경·본인 권한 변경 | `detail`로 원인 확인 |
