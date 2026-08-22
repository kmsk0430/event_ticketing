# macOS/Linux curl Examples

모든 예시는 Spring Boot 서버가 `http://localhost:8080/api`로 실행 중인 상태를 기준으로 합니다.

로그인 후 응답의 `accessToken` 값을 셸 변수에 저장하면 각 요청에 직접 붙여 넣지 않아도 됩니다.

```bash
API_BASE="http://localhost:8080/api"
COOKIE_JAR="/tmp/event-ticketing-cookies.txt"

ACCESS_TOKEN=$(curl -s -c "$COOKIE_JAR" -X POST "$API_BASE/auth/login" \
  -H "Content-Type: application/json" \
  -d '{ "loginId": "test2", "password": "1111" }' \
  | sed -nE 's/.*"accessToken"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/p')
```

이후 인증이 필요한 요청은 `-H "Authorization: Bearer $ACCESS_TOKEN"`을 사용합니다.
토큰이 만료되면 refresh token 쿠키를 재사용해 access token만 다시 발급받을 수 있습니다.

```bash
ACCESS_TOKEN=$(curl -s -b "$COOKIE_JAR" -c "$COOKIE_JAR" -X POST "$API_BASE/auth/reissue" \
  | sed -nE 's/.*"accessToken"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/p')
```

## Member

```bash
curl -X POST "http://localhost:8080/api/members" \
  -H "Content-Type: application/json" \
  -d '{ "loginId": "test2", "password": "1111", "name": "tester", "phoneNumber": "01011111111" }'
```

## Auth

```bash
curl -X POST "http://localhost:8080/api/auth/login" \
  -H "Content-Type: application/json" \
  -d '{ "loginId": "test2", "password": "1111" }'
```

```bash
curl -X POST "http://localhost:8080/api/auth/reissue" \
  -b "$COOKIE_JAR" \
  -c "$COOKIE_JAR"
```

```bash
curl -X POST "http://localhost:8080/api/auth/logout" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

## Venue

```bash
curl -X POST "http://localhost:8080/api/admin/venues" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "name": "Concert Hall A", "address": "Seoul" }'
```

```bash
curl -X POST "http://localhost:8080/api/admin/venues/1/seats" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "section": "A", "rowName": "1", "seatNumber": "1", "x": 100, "y": 80, "seatType": "NORMAL" }'
```

```bash
curl -X POST "http://localhost:8080/api/admin/venues/1/seats/bulk" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "section": "A", "rowName": "1", "startNumber": 1, "endNumber": 20, "startX": 100, "startY": 80, "gapX": 28, "seatType": "NORMAL" }'
```

```bash
curl -X GET "http://localhost:8080/api/admin/venues/1/seats" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

## Event

```bash
curl -X POST "http://localhost:8080/api/admin/events" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "venueId": 1, "title": "Spring Concert" }'
```

```bash
curl -X GET "http://localhost:8080/api/events?title=Spring&page=0&size=20"
```

```bash
curl -X GET "http://localhost:8080/api/events/1"
```

```bash
curl -X POST "http://localhost:8080/api/admin/event-schedules" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "eventId": 1, "startsAt": "2026-08-20T19:00:00", "endsAt": "2026-08-20T21:00:00", "defaultPrice": 10000 }'
```

`includeEnded=false`는 종료 시간이 현재 시각보다 이후인 회차만 조회합니다.
끝난 회차까지 확인하려면 `includeEnded=true`로 조회합니다.

```bash
curl -X GET "http://localhost:8080/api/events/1/schedules?includeEnded=false"
```

```bash
curl -X GET "http://localhost:8080/api/event-schedules/1"
```

## Schedule Seat

회차 생성 시 공연장 좌석 기반으로 회차 좌석이 자동 생성됩니다.

```bash
curl -X GET "http://localhost:8080/api/event-schedules/1/seats" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

수동 생성이 필요할 때:

```bash
curl -X POST "http://localhost:8080/api/admin/schedule-seats" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "scheduleId": 1, "venueSeatId": 1, "price": 10000 }'
```

구역 일괄 가격 변경 (AVAILABLE 좌석만 변경, SEAT_MANAGE 권한):

```
curl -X PATCH "http://localhost:8080/api/admin/event-schedules/1/sections/A/price" \
  -H "Authorization: Bearer $ADMIN_ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"price": 20000}'
```

개별 좌석 가격 변경:

```
curl -X PATCH "http://localhost:8080/api/admin/schedule-seats/1/price" \
  -H "Authorization: Bearer $ADMIN_ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"price": 15000}'
```

## Reservation

```bash
curl -X POST "http://localhost:8080/api/reservations/hold" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

```bash
curl -X GET "http://localhost:8080/api/reservations/me" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

```bash
curl -X GET "http://localhost:8080/api/reservations/1" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

```bash
curl -X PATCH "http://localhost:8080/api/reservations/1/cancel" \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

부하 테스트 비교용 선점 API:

```bash
curl -X POST "http://localhost:8080/api/reservations/conditional/hold" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

```bash
curl -X POST "http://localhost:8080/api/reservations/pessimistic/hold" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

## Payment

```bash
curl -X POST "http://localhost:8080/api/payments/toss/ready" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "reservationId": 1 }'
```

Toss 결제창 성공 후 받은 값을 사용합니다.

```bash
curl -X POST "http://localhost:8080/api/payments/toss/confirm" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -d '{ "paymentKey": "<PAYMENT_KEY>", "orderId": "<ORDER_ID>", "amount": 10000 }'
```

## Monitoring

```bash
curl -X GET "http://localhost:8080/api/actuator/health"
```

```bash
curl -X GET "http://localhost:8080/api/actuator/prometheus"
```
