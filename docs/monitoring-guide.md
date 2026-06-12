# Prometheus + Grafana Monitoring Guide

이 문서는 이번 프로젝트에 추가한 Prometheus + Grafana 모니터링 설정을 처음 보는 사람도 이해할 수 있게 정리한다.

목표는 단순히 설정 파일을 설명하는 것이 아니라, "왜 이 도구가 필요한지", "각 설정이 어떤 역할을 하는지", "k6 부하 테스트와 어떻게 연결되는지"를 이해하는 것이다.

## 왜 모니터링을 붙이는가

이 프로젝트의 핵심 관심사는 좌석 선점 동시성 처리다.

비교하고 싶은 방식은 다음과 같다.

```text
Redis 기반 좌석 선점
비관적 락 기반 좌석 선점
조건부 UPDATE 기반 좌석 선점
```

k6는 클라이언트 입장에서 이런 값을 보여준다.

```text
요청 성공률
요청 실패율
평균 응답 시간
p95/p99 응답 시간
초당 요청 수
```

하지만 k6만으로는 서버 내부에서 무슨 일이 일어났는지 알기 어렵다.

예를 들어 비관적 락 방식이 느려졌다고 해도, 원인이 무엇인지는 따로 봐야 한다.

```text
DB 커넥션 풀이 꽉 찼는가?
Tomcat 요청 처리 스레드가 부족했는가?
JVM 메모리나 GC 문제가 있었는가?
특정 API 응답 시간이 튀었는가?
```

Prometheus와 Grafana는 이 서버 내부 상태를 숫자와 그래프로 볼 수 있게 해준다.

## 전체 구조

이번 구성은 Spring Boot 앱까지 Docker에 올리지 않는다.

Spring Boot 앱은 기존처럼 로컬에서 실행하고, Prometheus와 Grafana만 Docker Compose로 띄운다.

```text
k6
  -> Spring Boot API
  -> http://localhost:8080/api

Spring Boot Actuator
  -> http://localhost:8080/api/actuator/prometheus

Prometheus
  -> Spring Boot의 /actuator/prometheus를 주기적으로 수집

Grafana
  -> Prometheus에 저장된 데이터를 그래프로 표시
```

Docker 컨테이너 안의 Prometheus가 Mac에서 실행 중인 Spring Boot 앱을 바라봐야 하므로 `host.docker.internal:8080`을 사용한다.

```text
Prometheus container
  -> host.docker.internal:8080/api/actuator/prometheus
```

## Prometheus란 무엇인가

Prometheus는 메트릭을 수집하고 저장하는 도구다.

메트릭은 서버 상태를 숫자로 표현한 값이다.

예시:

```text
HTTP 요청 수
HTTP 응답 시간
JVM 메모리 사용량
GC 횟수
Tomcat 스레드 수
HikariCP DB 커넥션 수
```

Spring Boot 앱이 `/actuator/prometheus` 주소로 이런 숫자들을 노출하면, Prometheus가 일정 주기로 이 주소를 호출해서 데이터를 가져간다.

이 과정을 scrape라고 한다.

```text
Prometheus가 5초마다 Spring Boot 앱의 메트릭을 긁어감
```

Prometheus가 보는 데이터는 예쁜 화면이 아니라 텍스트다.

예:

```text
# HELP jvm_memory_used_bytes The amount of used memory
# TYPE jvm_memory_used_bytes gauge
jvm_memory_used_bytes{application="event-ticketing",area="heap",id="G1 Eden Space"} 12345678

# HELP http_server_requests_seconds HTTP server request timing
# TYPE http_server_requests_seconds_count counter
http_server_requests_seconds_count{application="event-ticketing",method="POST",uri="/reservations/hold",status="200"} 10
```

Prometheus는 이 숫자들을 시간 순서대로 저장한다.

```text
16:00 요청 수 10
16:01 요청 수 50
16:02 요청 수 300
```

그래서 Prometheus는 다음 역할을 한다.

```text
메트릭 수집기
시계열 데이터베이스
PromQL 쿼리 엔진
```

## Grafana란 무엇인가

Grafana는 Prometheus에 저장된 데이터를 그래프로 보여주는 도구다.

Prometheus만으로도 간단한 그래프는 볼 수 있지만, 매번 PromQL 쿼리를 직접 입력해야 해서 불편하다.

Grafana를 쓰면 여러 지표를 한 화면에 대시보드로 구성할 수 있다.

예:

```text
HTTP Requests per Second
HTTP Average Response Time
HTTP 5xx Error Rate
JVM Memory Used
Tomcat Threads
HikariCP Connections
```

즉 역할을 나누면 다음과 같다.

```text
Spring Boot Actuator:
서버 상태를 숫자로 노출하는 센서

Prometheus:
그 숫자를 주기적으로 수집하고 저장하는 저장소

Grafana:
저장된 숫자를 사람이 보기 쉬운 그래프로 보여주는 화면
```

## 이번 작업에서 추가한 파일

```text
build.gradle
src/main/resources/application.yaml
src/main/java/com/eventticketing/global/config/security/SecurityConfig.java
src/test/java/com/eventticketing/global/config/security/SecurityConfigTest.java
docker-compose.monitoring.yml
monitoring/prometheus/prometheus.yml
monitoring/grafana/provisioning/datasources/prometheus.yml
monitoring/grafana/provisioning/dashboards/event-ticketing.yml
monitoring/grafana/dashboards/event-ticketing-overview.json
docs/monitoring.md
docs/monitoring-guide.md
```

## build.gradle 설정

추가한 의존성:

```gradle
implementation 'org.springframework.boot:spring-boot-starter-actuator'
implementation 'io.micrometer:micrometer-registry-prometheus'
```

### spring-boot-starter-actuator

Spring Boot 앱의 운영 상태를 볼 수 있는 endpoint를 제공한다.

예:

```text
/actuator/health
/actuator/info
/actuator/metrics
/actuator/prometheus
```

Actuator가 없으면 Spring Boot 앱은 이런 운영/관측 endpoint를 제공하지 않는다.

### micrometer-registry-prometheus

Micrometer 메트릭을 Prometheus가 읽을 수 있는 형식으로 변환한다.

Micrometer는 Spring Boot에서 메트릭을 다루는 표준 계층이다.

정리하면:

```text
Spring Boot 내부 지표
  -> Micrometer
  -> Prometheus registry
  -> /actuator/prometheus
```

## application.yaml 설정

추가한 설정:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  endpoint:
    health:
      show-details: always
    prometheus:
      access: read-only
  metrics:
    tags:
      application: ${spring.application.name}
  prometheus:
    metrics:
      export:
        enabled: true
```

### management

Actuator 관련 설정의 최상위 키다.

일반 애플리케이션 설정은 `spring`, `server` 아래에 있고, Actuator 설정은 `management` 아래에 둔다.

### endpoints.web.exposure.include

HTTP로 노출할 Actuator endpoint 목록이다.

```yaml
include: health,info,prometheus,metrics
```

현재 context path가 `/api`라서 실제 주소는 다음과 같다.

```text
GET /api/actuator/health
GET /api/actuator/info
GET /api/actuator/prometheus
GET /api/actuator/metrics
```

주의할 점:

```text
exposure는 URL을 만들겠다는 뜻이다.
비로그인 허용 여부는 SecurityConfig에서 따로 정한다.
```

즉 `metrics`를 exposure에 넣었다고 해서 자동으로 공개되는 것은 아니다.

### endpoint.health.show-details

```yaml
health:
  show-details: always
```

`/api/actuator/health` 응답에 상세 정보를 보여준다.

단순 응답:

```json
{
  "status": "UP"
}
```

상세 응답 예시:

```json
{
  "status": "UP",
  "components": {
    "db": {
      "status": "UP"
    }
  }
}
```

로컬 학습용이라 `always`로 두었다.

운영 환경에서는 내부 정보가 드러날 수 있으므로 보통 더 제한한다.

```text
local/dev: always 가능
prod: when-authorized 또는 never 권장
```

### endpoint.prometheus.access

```yaml
prometheus:
  access: read-only
```

Spring Boot 3.5 계열에서 Actuator endpoint의 접근 수준을 정하는 설정이다.

Prometheus endpoint는 데이터를 바꾸는 기능이 아니라 읽는 기능이므로 `read-only`로 둔다.

여기서 헷갈리기 쉬운 점:

```text
application.yaml의 access:
Actuator endpoint 자체가 사용 가능한지 정한다.

SecurityConfig의 permitAll:
HTTP 요청을 비로그인 사용자에게 허용할지 정한다.
```

두 설정이 함께 맞아야 `/api/actuator/prometheus`를 정상 호출할 수 있다.

이번 작업 중 처음 테스트가 실패했던 이유도 이와 관련 있다. Prometheus endpoint가 실제로 등록되지 않아서 `/actuator/prometheus` 요청이 정적 리소스 요청처럼 처리되었다.

### metrics.tags.application

```yaml
metrics:
  tags:
    application: ${spring.application.name}
```

모든 메트릭에 공통 태그를 붙인다.

현재 앱 이름:

```yaml
spring:
  application:
    name: event-ticketing
```

그래서 메트릭에는 다음 태그가 붙는다.

```text
application="event-ticketing"
```

예:

```text
jvm_memory_used_bytes{application="event-ticketing",area="heap"} 12345678
```

이 태그가 있으면 Grafana 쿼리에서 이 애플리케이션의 지표만 골라 볼 수 있다.

```promql
http_server_requests_seconds_count{application="event-ticketing"}
```

실무에서는 여러 서비스가 같은 Prometheus에 메트릭을 보내므로 `application`, `service`, `env` 같은 공통 태그가 중요하다.

### prometheus.metrics.export.enabled

```yaml
prometheus:
  metrics:
    export:
      enabled: true
```

Micrometer가 Prometheus 형식으로 메트릭을 내보내도록 켠다.

의존성만으로 자동 활성화되는 경우도 있지만, 이번 프로젝트에서는 의도를 명확히 하기 위해 설정했다.

## SecurityConfig 설정

추가한 설정:

```java
.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/info", "/actuator/prometheus").permitAll()
```

이 설정은 비로그인 사용자가 다음 endpoint를 호출할 수 있게 한다.

```text
GET /api/actuator/health
GET /api/actuator/info
GET /api/actuator/prometheus
```

Prometheus는 로그인 토큰을 들고 scrape하지 않는다.

그래서 `/api/actuator/prometheus`는 비로그인으로 열어야 Prometheus가 메트릭을 수집할 수 있다.

하지만 모든 Actuator endpoint를 여는 것은 위험하다.

그래서 `/api/actuator/metrics`는 exposure에는 포함하지만 비로그인 공개는 하지 않았다.

현재 정책:

```text
비로그인 허용:
- GET /api/actuator/health
- GET /api/actuator/info
- GET /api/actuator/prometheus

인증 필요:
- GET /api/actuator/metrics
- 그 외 actuator endpoint
```

운영 환경에서는 Prometheus endpoint도 내부망에서만 접근하게 하거나 인증 뒤에 두는 것이 좋다.

## SecurityConfigTest 설정

추가한 테스트:

```text
비로그인 사용자가 Prometheus 메트릭을 조회할 수 있다
비로그인 사용자는 일반 Actuator metrics endpoint를 조회할 수 없다
```

이 테스트의 의미:

```text
/actuator/prometheus는 Prometheus가 긁어가야 하므로 열려 있어야 한다.
/actuator/metrics는 더 일반적인 내부 메트릭 조회 endpoint이므로 막혀 있어야 한다.
```

즉 단순히 "메트릭이 보인다"만 확인한 것이 아니라, 공개 범위가 의도대로 제한되어 있는지도 확인한다.

## docker-compose.monitoring.yml

이 파일은 Prometheus와 Grafana를 Docker Compose로 실행하기 위한 설정이다.

Spring Boot 앱은 여기 포함하지 않는다.

이유:

```text
현재 목표는 앱 Docker화가 아니라 로컬 모니터링 환경 구성이다.
앱은 기존처럼 ./gradlew bootRun으로 실행한다.
Prometheus/Grafana만 Docker로 띄워 재현성을 확보한다.
```

### Prometheus 서비스

```yaml
prometheus:
  image: prom/prometheus:v3.5.0
  container_name: event-ticketing-prometheus
  ports:
    - "9090:9090"
  volumes:
    - ./monitoring/prometheus/prometheus.yml:/etc/prometheus/prometheus.yml:ro
    - prometheus-data:/prometheus
  extra_hosts:
    - "host.docker.internal:host-gateway"
```

의미:

```text
image:
사용할 Prometheus Docker 이미지

ports:
Mac의 9090 포트를 컨테이너 9090 포트에 연결

volumes:
프로젝트의 prometheus.yml을 컨테이너 안 설정 파일로 연결

prometheus-data:
Prometheus가 수집한 데이터를 저장할 Docker volume

extra_hosts:
컨테이너에서 host.docker.internal 이름으로 호스트 머신에 접근하게 함
```

Prometheus UI:

```text
http://localhost:9090
```

### Grafana 서비스

```yaml
grafana:
  image: grafana/grafana:12.1.1
  container_name: event-ticketing-grafana
  ports:
    - "3000:3000"
  environment:
    GF_SECURITY_ADMIN_USER: admin
    GF_SECURITY_ADMIN_PASSWORD: admin
    GF_USERS_ALLOW_SIGN_UP: "false"
  volumes:
    - grafana-data:/var/lib/grafana
    - ./monitoring/grafana/provisioning:/etc/grafana/provisioning:ro
    - ./monitoring/grafana/dashboards:/var/lib/grafana/dashboards:ro
```

의미:

```text
ports:
Mac의 3000 포트를 Grafana에 연결

GF_SECURITY_ADMIN_USER / PASSWORD:
로컬 Grafana 로그인 계정

GF_USERS_ALLOW_SIGN_UP:
새 사용자 가입 비활성화

provisioning volume:
Grafana datasource와 dashboard를 자동 등록

dashboards volume:
대시보드 JSON 파일을 Grafana 컨테이너에 연결
```

Grafana UI:

```text
http://localhost:3000
```

로컬 계정:

```text
admin / admin
```

주의:

```text
admin/admin은 로컬 학습용이다.
운영 환경에서는 절대 그대로 쓰면 안 된다.
```

## Prometheus 설정

파일:

```text
monitoring/prometheus/prometheus.yml
```

내용:

```yaml
global:
  scrape_interval: 5s
  evaluation_interval: 5s

scrape_configs:
  - job_name: event-ticketing-api
    metrics_path: /api/actuator/prometheus
    static_configs:
      - targets:
          - host.docker.internal:8080
        labels:
          application: event-ticketing
```

### scrape_interval

```yaml
scrape_interval: 5s
```

Prometheus가 5초마다 메트릭을 수집한다.

부하 테스트 중 변화를 빠르게 보고 싶어서 5초로 잡았다.

너무 짧게 잡으면 Prometheus와 애플리케이션에 부담이 될 수 있다.

### job_name

```yaml
job_name: event-ticketing-api
```

수집 대상의 이름이다.

Prometheus UI에서 target을 볼 때 이 이름으로 보인다.

### metrics_path

```yaml
metrics_path: /api/actuator/prometheus
```

Prometheus가 호출할 메트릭 endpoint 경로다.

이 프로젝트는 `server.servlet.context-path: /api`를 사용하므로 `/api`가 앞에 붙는다.

### targets

```yaml
targets:
  - host.docker.internal:8080
```

Prometheus 컨테이너에서 Spring Boot 앱을 찾는 주소다.

Spring Boot 앱은 Mac 호스트에서 실행 중이고, Prometheus는 Docker 컨테이너 안에서 실행된다.

컨테이너 안에서 `localhost:8080`을 호출하면 컨테이너 자기 자신을 보게 된다.

그래서 호스트 머신을 가리키는 `host.docker.internal`을 사용한다.

## Grafana datasource 설정

파일:

```text
monitoring/grafana/provisioning/datasources/prometheus.yml
```

내용:

```yaml
apiVersion: 1

datasources:
  - name: Prometheus
    uid: Prometheus
    type: prometheus
    access: proxy
    url: http://prometheus:9090
    isDefault: true
    editable: true
```

의미:

```text
name:
Grafana에서 보이는 datasource 이름

uid:
대시보드 JSON에서 이 datasource를 참조할 고정 ID

type:
Prometheus datasource

access: proxy:
브라우저가 직접 Prometheus에 접근하지 않고 Grafana 서버가 대신 요청

url:
Grafana 컨테이너에서 Prometheus 컨테이너로 접근하는 주소

isDefault:
기본 datasource로 사용
```

Docker Compose 안에서는 서비스 이름이 DNS처럼 동작한다.

그래서 Grafana 컨테이너는 Prometheus를 다음 주소로 찾을 수 있다.

```text
http://prometheus:9090
```

## Grafana dashboard provisioning 설정

파일:

```text
monitoring/grafana/provisioning/dashboards/event-ticketing.yml
```

내용:

```yaml
apiVersion: 1

providers:
  - name: Event Ticketing
    folder: Event Ticketing
    type: file
    options:
      path: /var/lib/grafana/dashboards
```

의미:

```text
Grafana가 /var/lib/grafana/dashboards 아래의 JSON 파일을 읽어서
대시보드로 자동 등록한다.
```

즉 Grafana UI에서 직접 대시보드를 만들지 않아도, 프로젝트에 포함된 JSON 파일이 자동으로 등록된다.

## Grafana dashboard JSON

파일:

```text
monitoring/grafana/dashboards/event-ticketing-overview.json
```

이 파일은 Grafana 대시보드 정의다.

포함된 패널:

```text
HTTP Requests per Second
HTTP Average Response Time
HTTP 5xx Error Rate
JVM Memory Used
Tomcat Threads
HikariCP Connections
```

### HTTP Requests per Second

사용 쿼리:

```promql
sum by (uri, method) (
  rate(http_server_requests_seconds_count{application="event-ticketing", uri!="UNKNOWN"}[1m])
)
```

의미:

```text
최근 1분 동안 API 요청 수가 초당 얼마나 들어오는지 계산한다.
uri와 method별로 나눠서 보여준다.
```

k6 테스트 중 요청량이 실제로 올라가는지 볼 수 있다.

### HTTP Average Response Time

사용 쿼리:

```promql
sum by (uri, method) (
  rate(http_server_requests_seconds_sum{application="event-ticketing", uri!="UNKNOWN"}[1m])
)
/
sum by (uri, method) (
  rate(http_server_requests_seconds_count{application="event-ticketing", uri!="UNKNOWN"}[1m])
)
```

의미:

```text
응답 시간 총합 / 요청 수 = 평균 응답 시간
```

예를 들어 비관적 락 테스트 중 평균 응답 시간이 올라가면 이 패널에서 확인할 수 있다.

### HTTP 5xx Error Rate

사용 쿼리:

```promql
sum(rate(http_server_requests_seconds_count{application="event-ticketing", status=~"5.."}[1m]))
/
sum(rate(http_server_requests_seconds_count{application="event-ticketing"}[1m]))
```

의미:

```text
전체 요청 중 5xx 서버 에러 비율
```

주의:

```text
좌석 선점 충돌로 발생하는 409 Conflict는 5xx가 아니다.
따라서 기대 가능한 충돌과 서버 장애를 구분해서 볼 수 있다.
```

### JVM Memory Used

사용 쿼리:

```promql
sum by (area) (
  jvm_memory_used_bytes{application="event-ticketing"}
)
```

의미:

```text
JVM 메모리 사용량을 heap/nonheap 영역별로 본다.
```

부하 테스트 중 메모리가 계속 증가하면 메모리 누수나 과도한 객체 생성을 의심할 수 있다.

### Tomcat Threads

사용 쿼리:

```promql
tomcat_threads_busy_threads{application="event-ticketing"}
tomcat_threads_current_threads{application="event-ticketing"}
```

의미:

```text
현재 Tomcat 스레드 수
요청 처리 중인 busy thread 수
```

트래픽이 몰렸을 때 busy thread가 계속 높게 유지되면 요청 처리 병목을 의심할 수 있다.

### HikariCP Connections

사용 쿼리:

```promql
hikaricp_connections_active{application="event-ticketing"}
hikaricp_connections_idle{application="event-ticketing"}
```

의미:

```text
active:
현재 사용 중인 DB 커넥션 수

idle:
놀고 있는 DB 커넥션 수
```

비관적 락 방식은 DB 트랜잭션과 락 대기 때문에 커넥션을 오래 잡을 수 있다.

그래서 Redis 방식과 비관적 락 방식을 비교할 때 HikariCP 지표가 중요하다.

## 실행 순서

Docker 설치 전에는 Spring Boot endpoint까지만 확인할 수 있다.

```bash
./gradlew bootRun
```

확인:

```text
http://localhost:8080/api/actuator/prometheus
```

Docker 설치 후:

```bash
docker compose -f docker-compose.monitoring.yml up -d
```

확인 주소:

```text
Prometheus: http://localhost:9090
Grafana:    http://localhost:3000
```

Prometheus에서 target 확인:

```text
Status > Targets > event-ticketing-api
```

상태가 `UP`이면 Prometheus가 Spring Boot 앱의 메트릭을 정상 수집 중이라는 뜻이다.

Grafana에서는 `Event Ticketing / Event Ticketing Overview` 대시보드를 확인한다.

## k6 테스트와 함께 보는 방법

실행 순서:

```text
1. Spring Boot 앱 실행
2. Prometheus/Grafana 실행
3. Grafana 대시보드 열기
4. k6 테스트 실행
5. k6 결과와 Grafana 지표를 같이 비교
```

Redis 방식:

```bash
k6 run -e HOLD_IMPL=redis -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m k6/reservation-hold-contention.js
```

비관적 락 방식:

```bash
k6 run -e HOLD_IMPL=pessimistic -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m k6/reservation-hold-contention.js
```

조건부 UPDATE 방식:

```bash
k6 run -e HOLD_IMPL=db -e SCENARIO=once_warm -e MEMBER_COUNT=500 -e VUS=500 -e START_DELAY_SECONDS=10 -e WARM_UP_SPREAD_SECONDS=10 -e SETUP_TIMEOUT=2m k6/reservation-hold-contention.js
```

비교 포인트:

```text
k6:
- 성공 수
- 충돌 수
- p95/p99 응답 시간

Grafana:
- API RPS
- 평균 응답 시간
- Tomcat busy threads
- HikariCP active connections
- JVM memory
```

포트폴리오에서 설명할 때는 단순히 "Redis가 더 빨랐다"보다 다음처럼 설명하는 것이 좋다.

```text
Redis 방식은 좌석 선점 판단을 Redis 원자 연산으로 처리해 DB 락 경합을 줄였다.
비관적 락 방식은 DB row lock과 트랜잭션 대기 때문에 높은 동시성에서 커넥션 점유 시간이 늘어날 수 있다.
k6 결과에서 응답 시간 차이를 확인했고, Grafana에서 HikariCP/Tomcat 지표를 함께 보며 병목 위치를 해석했다.
```

## 보안 주의

Actuator endpoint는 내부 상태를 보여주므로 운영 환경에서는 조심해야 한다.

이번 로컬 설정:

```text
비로그인 허용:
- /api/actuator/health
- /api/actuator/info
- /api/actuator/prometheus

인증 필요:
- /api/actuator/metrics
- 그 외 endpoint
```

운영 환경 권장:

```text
Actuator endpoint는 내부망에서만 접근
Prometheus만 scrape 가능하도록 네트워크 제한
Grafana 기본 비밀번호 변경
민감 정보가 메트릭 label에 들어가지 않도록 주의
```

특히 Prometheus label에 사용자 ID, 토큰, 전화번호 같은 값을 넣으면 안 된다.

나쁜 예:

```text
reservation_hold_count{memberId="123"}
```

사용자가 늘어날수록 label 종류가 폭발한다. 이것을 high cardinality라고 한다.

좋은 예:

```text
reservation_hold_count{impl="redis", result="success"}
reservation_hold_count{impl="pessimistic", result="conflict"}
```

label 종류가 제한되어 있고, 비교 분석에도 좋다.

## 현재 검증한 것과 아직 못 한 것

검증 완료:

```text
YAML 문법 확인
Grafana dashboard JSON 문법 확인
전체 테스트 통과
/api/actuator/prometheus 실제 200 응답 확인
/api/actuator/metrics 실제 401 응답 확인
```

아직 못 한 것:

```text
Docker Desktop 미설치로 docker compose 실행 검증은 아직 못 함
Prometheus target UP 확인은 아직 못 함
Grafana dashboard 실제 화면 확인은 아직 못 함
```

Docker 설치 후 확인할 명령:

```bash
docker compose -f docker-compose.monitoring.yml up -d
```

확인 후 종료:

```bash
docker compose -f docker-compose.monitoring.yml down
```

볼륨까지 삭제:

```bash
docker compose -f docker-compose.monitoring.yml down -v
```

