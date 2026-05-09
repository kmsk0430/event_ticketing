# k6 테스트 명령어

## API 서버 실행

```powershell
.\gradlew.bat bootRun
```

## 좌석 생성 부하 테스트

```powershell
k6 run .\k6\seat-create-load.js
```

```powershell
k6 run -e VUS=50 -e DURATION=1m .\k6\seat-create-load.js
```

## 예약 선점 경합 테스트

```powershell
k6 run .\k6\reservation-hold-contention.js
```

```powershell
k6 run -e MEMBER_COUNT=100 -e VUS=100 -e DURATION=30s .\k6\reservation-hold-contention.js
```

## 원샷 경합 테스트

```powershell
k6 run -e SCENARIO=once -e MEMBER_COUNT=100 -e VUS=100 .\k6\reservation-hold-contention.js
```

```powershell
k6 run -e SCENARIO=once -e MEMBER_COUNT=100 -e VUS=100 -e START_DELAY_SECONDS=10 .\k6\reservation-hold-contention.js
```

## warm-up 포함 원샷 경합 테스트

```powershell
k6 run -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

## Redis 예약 선점 테스트

```powershell
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

## 비관적 락 예약 선점 테스트

```powershell
k6 run -e HOLD_IMPL=pessimistic -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

## 조건부 UPDATE 예약 선점 테스트

```powershell
k6 run -e HOLD_IMPL=db -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m .\k6\reservation-hold-contention.js
```

## 15000 VU Redis 예약 선점 테스트

```powershell
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=15000 -e VUS=15000 -e START_DELAY_SECONDS=30 -e WARM_UP_SPREAD_SECONDS=30 -e SETUP_TIMEOUT=5m -e DURATION=60s .\k6\reservation-hold-contention.js
```

## API 주소 변경

```powershell
k6 run -e BASE_URL=http://localhost:8080/api .\k6\seat-create-load.js
```
