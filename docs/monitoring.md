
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
