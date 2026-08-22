# Windows PowerShell curl Examples

모든 예시는 Spring Boot 서버가 `http://localhost:8080/api`로 실행 중인 상태를 기준으로 합니다.

로그인 후 응답의 `accessToken` 값을 각 요청의 `<ACCESS_TOKEN>` 자리에 넣어 실행합니다.

## Member

```powershell
curl.exe -X POST "http://localhost:8080/api/members" `
  -H "Content-Type: application/json" `
  -d '{ "loginId": "test1", "password": "1111", "name": "tester", "phoneNumber": "01011111111" }'
```

## Auth

```powershell
curl.exe -X POST "http://localhost:8080/api/auth/login" `
  -H "Content-Type: application/json" `
  -d '{ "loginId": "test1", "password": "1111" }'
```

```powershell
curl.exe -X POST "http://localhost:8080/api/auth/reissue" `
  -H "Cookie: refreshToken=<REFRESH_TOKEN>"
```

```powershell
curl.exe -X POST "http://localhost:8080/api/auth/logout" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

## Venue

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/venues" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "name": "Concert Hall A", "address": "Seoul" }'
```

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/venues/1/seats" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "section": "A", "rowName": "1", "seatNumber": "1", "x": 100, "y": 80, "seatType": "NORMAL" }'
```

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/venues/1/seats/bulk" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "section": "A", "rowName": "1", "startNumber": 1, "endNumber": 20, "startX": 100, "startY": 80, "gapX": 28, "seatType": "NORMAL" }'
```

```powershell
curl.exe -X GET "http://localhost:8080/api/admin/venues/1/seats" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

## Event

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/events" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "venueId": 1, "title": "Spring Concert" }'
```

```powershell
curl.exe -X GET "http://localhost:8080/api/events?title=Spring&page=0&size=20"
```

```powershell
curl.exe -X GET "http://localhost:8080/api/events/1"
```

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/event-schedules" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "eventId": 1, "startsAt": "2026-06-20T19:00:00", "endsAt": "2026-06-20T21:00:00", "defaultPrice": 10000 }'
```

```powershell
curl.exe -X GET "http://localhost:8080/api/events/1/schedules?includeEnded=false"
```

```powershell
curl.exe -X GET "http://localhost:8080/api/event-schedules/1"
```

## Schedule Seat

회차 생성 시 공연장 좌석 기반으로 회차 좌석이 자동 생성됩니다.

```powershell
curl.exe -X GET "http://localhost:8080/api/event-schedules/1/seats" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

수동 생성이 필요할 때:

```powershell
curl.exe -X POST "http://localhost:8080/api/admin/schedule-seats" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "scheduleId": 1, "venueSeatId": 1, "price": 10000 }'
```

구역 일괄 가격 변경 (AVAILABLE 좌석만 변경, SEAT_MANAGE 권한):

```
curl.exe -X PATCH "http://localhost:8080/api/admin/event-schedules/1/sections/A/price" `
  -H "Authorization: Bearer $ADMIN_ACCESS_TOKEN" `
  -H "Content-Type: application/json" `
  -d '{"price": 20000}'
```

개별 좌석 가격 변경:

```
curl.exe -X PATCH "http://localhost:8080/api/admin/schedule-seats/1/price" `
  -H "Authorization: Bearer $ADMIN_ACCESS_TOKEN" `
  -H "Content-Type: application/json" `
  -d '{"price": 15000}'
```

## Reservation

```powershell
curl.exe -X POST "http://localhost:8080/api/reservations/hold" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

```powershell
curl.exe -X GET "http://localhost:8080/api/reservations/me" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

```powershell
curl.exe -X GET "http://localhost:8080/api/reservations/1" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

```powershell
curl.exe -X PATCH "http://localhost:8080/api/reservations/1/cancel" `
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

부하 테스트 비교용 선점 API:

```powershell
curl.exe -X POST "http://localhost:8080/api/reservations/conditional/hold" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

```powershell
curl.exe -X POST "http://localhost:8080/api/reservations/pessimistic/hold" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "scheduleId": 1, "scheduleSeatId": 1 }'
```

## Payment

```powershell
curl.exe -X POST "http://localhost:8080/api/payments/toss/ready" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "reservationId": 1 }'
```

Toss 결제창 성공 후 받은 값을 사용합니다.

```powershell
curl.exe -X POST "http://localhost:8080/api/payments/toss/confirm" `
  -H "Content-Type: application/json" `
  -H "Authorization: Bearer <ACCESS_TOKEN>" `
  -d '{ "paymentKey": "<PAYMENT_KEY>", "orderId": "<ORDER_ID>", "amount": 10000 }'
```

## Monitoring

```powershell
curl.exe -X GET "http://localhost:8080/api/actuator/health"
```

```powershell
curl.exe -X GET "http://localhost:8080/api/actuator/prometheus"
```
