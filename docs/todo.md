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
- 예약 만료
- 예약 취소
- 만료된 선점 예약을 처리하는 스케줄러
- k6 기반 좌석 선점 부하 테스트
- Prometheus + Grafana 로컬 모니터링 설정 (Docker 실행 검증 대기)

## 완료

### 예약 취소 (완료)

`PATCH /reservations/{reservationId}/cancel`로 구현 완료.

확정된 정책:

- 본인 예약만 취소 가능하다. `findByIdAndMemberIdForUpdate`로 조회해 없는 예약과 다른 회원의 예약을 동일하게 `Reservation not found.`로 처리한다.
- 취소 가능한 상태는 `HOLD`, `RESERVED`다. `EXPIRED`/`CANCELED`는 취소할 수 없다.
- 취소 시 회차 좌석 상태를 `AVAILABLE`로 되돌리고 Redis 선점 키를 삭제한다.
- `ReservationStatus`에 `CANCELED`를 추가했다.

### 이벤트/회차 조회 (완료)

구현한 API:

```text
GET /events?title=&page=&size=&sort=   이벤트 목록 (페이징, 제목 검색)
GET /events/{eventId}                  이벤트 상세
GET /events/{eventId}/schedules?includeEnded=  특정 이벤트의 회차 목록
GET /event-schedules/{scheduleId}      회차 상세
```

확정된 정책:

- 이벤트 목록은 `Pageable` 기반 페이징을 사용하고 `PageResponse`로 감싸 반환한다. 기본 정렬은 `id` 내림차순(최신순)이며 `sort` 파라미터로 변경할 수 있다.
- `title` 파라미터로 제목 부분 일치 검색을 지원한다(대소문자 무시, 미지정 시 전체 조회).
- 회차 목록은 시작일(`startsAt`) 오름차순으로 정렬한다.
- `includeEnded`(기본 `false`)가 `false`면 `endsAt`이 현재 시각 이후인 회차만 반환해 종료된 회차를 제외한다.
- 단건 조회 시 없는 이벤트는 `Event not found.`, 없는 회차는 `Event schedule not found.`로 처리한다(기존 컨벤션에 맞춰 `IllegalArgumentException`).

### Prometheus + Grafana 모니터링 (설정 완료 / Docker 실행 검증 대기)

이 프로젝트는 좌석 선점 동시성 처리와 k6 부하 테스트가 중요한 강점이다. Prometheus와 Grafana를 붙이면 부하 테스트 중 서버 상태를 수치와 대시보드로 확인할 수 있다.

구현한 범위:

```text
Spring Boot Actuator
Micrometer Prometheus registry
Prometheus 설정
Grafana 대시보드
docker-compose.monitoring.yml
docs/monitoring.md
```

확인 완료:

- `/api/actuator/prometheus`가 Prometheus 형식 메트릭을 반환한다.
- `/api/actuator/metrics`는 인증이 필요하다.
- Prometheus/Grafana 설정 파일의 YAML/JSON 문법을 확인했다.
- 전체 테스트가 통과했다.

남은 확인:

- Docker Desktop 설치 후 `docker compose -f docker-compose.monitoring.yml up -d` 실행
- Prometheus target `event-ticketing-api`가 `UP`인지 확인
- Grafana `Event Ticketing Overview` 대시보드가 자동 등록되는지 확인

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

예상 Spring Boot 설정:

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus,metrics
  endpoint:
    health:
      show-details: always
```

현재 프로젝트는 `server.servlet.context-path: /api`를 사용하므로 Prometheus 메트릭 엔드포인트는 아래처럼 노출된다.

```text
http://localhost:8080/api/actuator/prometheus
```

## 우선순위

### 1. Docker 설치 후 모니터링 실행 검증

Docker Desktop 설치 후 Prometheus와 Grafana를 실제로 실행해 Spring Boot 앱을 scrape하고 대시보드가 정상 표시되는지 확인한다.

확인할 항목:

```text
Prometheus target UP
Grafana datasource 연결
Grafana dashboard 자동 등록
k6 테스트 중 HTTP/JVM/Tomcat/HikariCP 지표 표시
```

### 2. 관리자/사용자 권한 분리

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

### 3. 테스트용 예약 API 분리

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

### 4. 결제 흐름

현재 예약 확정은 결제 없이 바로 `RESERVED` 상태로 변경된다. 실서비스에 가까워지려면 결제 도메인이 필요하다.

추가 후보:

```text
Payment
PaymentStatus
POST /payments
POST /payments/{paymentId}/confirm
POST /payments/{paymentId}/fail
```

상태 흐름 예시:

```text
HOLD -> PAYMENT_PENDING -> RESERVED
HOLD -> PAYMENT_FAILED -> EXPIRED 또는 CANCELED
```

초기에는 외부 PG 연동 없이 mock payment로 시작해도 된다.

### 5. DB 마이그레이션/운영 설정

현재 local 설정의 `spring.jpa.hibernate.ddl-auto`가 `create`로 되어 있어 애플리케이션 재시작 시 테이블이 다시 생성된다. 개발 초기에는 편하지만 기능이 쌓이면 데이터 보존과 변경 이력 관리가 필요하다.

개선 방향:

```text
local: update 또는 validate
test: create-drop 유지
prod: validate
schema migration: Flyway 또는 Liquibase 도입
```

### 6. Git 브랜치 워크플로우 정리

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

## 추천 진행 순서

```text
1. Docker 설치 후 모니터링 실행 검증
2. 관리자/사용자 권한 분리
3. 테스트용 예약 API 분리
4. 결제 흐름
5. DB 마이그레이션
6. Git 브랜치 워크플로우 정리
```

## 판단 근거

이벤트/회차 조회와 Prometheus + Grafana 모니터링 설정까지 완료되어 사용자가 공연을 선택하는 입구와 부하 테스트 중 서버 상태를 보는 기반이 갖춰졌다. Docker 설치 후 실제 Prometheus scrape와 Grafana 대시보드 표시를 확인한 뒤, 권한 분리와 테스트 API 정리로 운영 품질을 높이고 결제와 DB 마이그레이션으로 서비스 완성도를 높인다. Git 브랜치 워크플로우는 기능 자체는 아니지만 회사 협업을 위해 따로 정리하고 연습할 항목으로 둔다.
