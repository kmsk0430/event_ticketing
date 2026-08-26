
# Monitoring

이 문서는 로컬 개발 환경에서 Spring Boot Actuator, Prometheus, Grafana로 이벤트 티켓팅 서버를 관찰하는 방법을 정리한다.

## 구성

```text
k6 또는 브라우저
  -> Spring Boot API
  -> /api/actuator/prometheus
  <- Prometheus scrape
  <- Grafana dashboard
```

- Spring Boot 앱은 기존처럼 로컬에서 실행한다.
- Prometheus와 Grafana만 Docker Compose로 실행한다.
- Prometheus는 Docker 컨테이너에서 호스트 Mac의 `localhost:8080` 앱을 바라봐야 하므로 `host.docker.internal:8080`을 사용한다.

## Spring Boot 실행

```bash
./gradlew bootRun
```

메트릭 엔드포인트:

```text
http://localhost:8080/api/actuator/prometheus
```

## 결제 지표

PG 승인 이후 결제가 어떻게 마무리됐는지 보는 지표다. 이름과 태그는 `PaymentMetrics`에만 둔다.

| 지표 | 태그 | 의미 |
|---|---|---|
| `payment_confirm_total` | `outcome=finalized` | 승인과 예약 확정까지 완료 |
| | `outcome=pending_recovery` | 승인은 됐지만 확정이 미뤄져 복구로 넘어감 |
| `payment_finalize_retry_total` | — | 예약 확정 즉시 재시도 횟수 |
| `payment_compensation_total` | `trigger=confirm` \| `recovery` | 승인된 결제를 되돌린 보상 취소 |
| `payment_recovery_total` | `status`, `outcome=recovered` \| `failed` | 복구 스케줄러 처리 결과 |
| `payment_manual_review_total` | `status` | 재시도 상한 초과로 자동 처리에서 이탈 |

보는 법:

- `payment_compensation_total`은 **사용자 돈이 오간 건**이다. 평소 0에 가까워야 하고 늘면 원인을 봐야 한다.
- `pending_recovery` 비율이 오르면 좌석 경합이나 DB 부하를 의심한다. 확정이 미뤄질 뿐 실패는 아니다.
- `payment_manual_review_total`은 자동 처리에서 빠진 건의 추이를 로컬에서 확인하는 지표다.

카운터는 기동 시 0으로 미리 등록한다. 한 번도 일어나지 않은 사건이라도 시계열이 있어야
대시보드가 "데이터 없음"으로 뜨지 않고 `rate()` 기반 알림이 동작한다.

## Prometheus와 Grafana 실행

Docker Desktop 설치와 실행이 필요하다.

```bash
docker compose -f docker-compose.monitoring.yml up -d
```

접속 주소:

```text
Prometheus: http://localhost:9090
Grafana:    http://localhost:3000
```

Grafana 로컬 계정:

```text
id: admin
password: admin
```

종료:

```bash
docker compose -f docker-compose.monitoring.yml down
```

볼륨까지 삭제:

```bash
docker compose -f docker-compose.monitoring.yml down -v
```

## Prometheus 확인

Prometheus UI에서 `Status > Targets`로 들어가 `event-ticketing-api`가 `UP`인지 확인한다.

간단한 쿼리:

```promql
up{job="event-ticketing-api"}
```

```promql
sum(rate(http_server_requests_seconds_count{application="event-ticketing"}[1m]))
```

```promql
sum(rate(http_server_requests_seconds_sum{application="event-ticketing"}[1m]))
/
sum(rate(http_server_requests_seconds_count{application="event-ticketing"}[1m]))
```

## Grafana 확인

Grafana에 로그인하면 `Event Ticketing / Event Ticketing Overview` 대시보드가 자동으로 등록된다.

기본 패널:

- HTTP Requests per Second
- HTTP Average Response Time
- HTTP 5xx Error Rate
- JVM Memory Used
- Tomcat Threads
- HikariCP Connections

## k6와 함께 보기

1. Spring Boot 앱을 실행한다.
2. Prometheus와 Grafana를 실행한다.
3. Grafana 대시보드를 열어둔다.
4. k6 예약 선점 테스트를 실행한다.

```bash
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m k6/reservation-hold-contention.js
```

비교할 때는 k6 결과와 Grafana 지표를 함께 본다.

- k6: 요청 성공률, 충돌 수, p95/p99 응답 시간
- Grafana: Tomcat thread, HikariCP connection, JVM memory, HTTP request/latency

## 보안 주의

이 구성은 로컬 개발과 포트폴리오 실험용이다.

- `/api/actuator/prometheus`, `/api/actuator/health`, `/api/actuator/info`만 비로그인 접근을 허용한다.
- `/api/actuator/metrics`는 인증이 필요하다.
- Grafana 기본 비밀번호 `admin/admin`은 로컬 전용이다.
- 운영 환경에서는 Actuator endpoint를 내부망 또는 인증 뒤에 둬야 한다.
