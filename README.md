# Event Ticketing

Spring Boot 기반 이벤트 티켓 예매 API 프로젝트입니다.

두 가지 질문에 답하는 것을 목표로 합니다.

1. **선점 동시성** — 티켓 오픈 순간 같은 좌석을 두고 경합하면 방식별로 무엇이 다른가?
   → Redis·조건부 업데이트·비관적 락을 같은 조건에서 측정·해석: [Seat Hold Benchmark](docs/seat-hold-benchmark.md)
2. **결제 정합성** — 경합의 승자가 돈으로 확정되는 동안 어떻게 잃지 않는가?
   → 멱등키, 사가식 상태 전이, 자동 복구와 운영자 개입 체계: [Payment Flow](docs/payment.md)

회원 인증, 공연장/좌석 관리, 이벤트 회차 관리, Redis 기반 좌석 선점, 예약, 결제까지 티켓 예매 서비스의 핵심 흐름을 구현합니다.

## Tech Stack

- Java 17
- Spring Boot 3.5
- Spring Security
- Spring Data JPA
- MariaDB (로컬 실행, Docker)
- H2 (테스트)
- Redis
- JWT
- Toss Payments 테스트 API
- JUnit 5, Mockito
- k6

## Features

- 회원 가입, 로그인, 토큰 재발급, 로그아웃
- 회원 정보 수정, 다중 기기 로그인, 기기별 로그아웃, 전체 세션을 폐기하는 회원 탈퇴
- 공연장 생성
- 공연장 좌석 단건/벌크 생성
- 이벤트 생성
- 이벤트 회차 생성
- 회차별 좌석 자동 생성
- 회차 좌석 구역별·개별 가격 관리 (관리자)
- 회차 좌석 조회
- Redis 기반 좌석 선점
- 예약 목록/상세 조회
- 예약 취소
- 만료된 예약 선점 자동 정리
- Toss 테스트 결제 준비/승인
- 결제 승인 후 예약 확정
- 결제 실패 및 보상 처리 기록

## Project Structure

```text
src/main/java/com/eventticketing
  admin
    controller
    service
    dto
  user
    controller
    service
    dto
  core
    auth
    admin
    event
    member
    payment
    reservation
    scheduleseat
    venue
  global
```

- `admin`: 관리자 진입점 (컨트롤러, 관리자 전용 서비스, DTO)
- `user`: 사용자 진입점 (컨트롤러, 사용자 유스케이스 서비스, DTO)
- `core`: 공유 커널 — 엔티티, 저장소, 상태 전이·정합성 로직, 스케줄러, 외부 PG 클라이언트
- `global`: 공통 응답, 예외 처리, 보안/JPA 설정

`admin`과 `user`는 서로 의존하지 않고 둘 다 `core`에만 의존한다. `core`는 어느 행위자도 모른다.
이 경계는 `ActorBoundaryArchTest`(ArchUnit)가 빌드에서 강제한다.

## Domain Overview

- `auth`: 로그인, 토큰 재발급, 로그아웃
- `member`: 회원 생성/조회/수정/탈퇴
- `venue`: 공연장과 공연장 좌석
- `event`: 이벤트와 이벤트 회차
- `scheduleseat`: 회차별 좌석 상태
- `reservation`: 좌석 선점, 예약 확정, 취소, 만료
- `payment`: 결제 준비, 승인, 취소 보상, 실패 이력

## Local Requirements

로컬 기본 프로필은 MariaDB와 Redis를 사용하며 둘 다 Docker Compose로 실행합니다.

```text
MariaDB: jdbc:mariadb://localhost:3306/event_ticketing
Redis:   localhost:6379
```

MariaDB와 Redis 실행:

```bash
docker compose -f docker-compose.db.yml up -d
```

중지(데이터 유지) / 데이터까지 초기화:

```bash
docker compose -f docker-compose.db.yml down
docker compose -f docker-compose.db.yml down -v
```

주요 설정 파일:

```text
src/main/resources/application.yaml
docker-compose.db.yml
```

local 프로필은 `ddl-auto: update`라 앱을 재시작해도 MariaDB 데이터가 유지됩니다.
영속화되는 Java enum은 MariaDB 네이티브 `ENUM`이 아니라 `VARCHAR` 컬럼에 이름으로 저장합니다.
시작 후 누락된 로컬 실제 검증용 계정도 자동으로 생성됩니다.

```text
최고 관리자: local_super_admin / 1111
일반 사용자: local_user / 1111
```

Redis는 AOF와 Docker named volume을 사용해 컨테이너 재시작 후에도 데이터를 유지합니다.

테스트 프로필은 H2 in-memory DB를 사용하며, 테스트 종료 시 스키마를 정리합니다.
자동화 테스트는 MariaDB·Redis 컨테이너 없이도 실행됩니다.

## Seed Data

수동 테스트용 시드 데이터를 넣습니다. 앱이 실행 중이어야 합니다.

```bash
python3 scripts/seed-local.py
```

생성되는 데이터:

```text
회원 5명 (test1~test5, 비밀번호 1111)
공연장 1개 (서울월드컵경기장 축소판)
  4스탠드(W/E/N/S) x 2층 x 4구역 = 32구역, 구역당 8열 x 20석 = 5,120석
이벤트 2개, 회차 5개 (회차마다 좌석 5,120석 자동 생성)
```

이미 이벤트가 있으면 중복 생성을 막기 위해 중단합니다.
처음부터 다시 넣으려면 `docker compose -f docker-compose.db.yml down -v`로 DB를 비운 뒤
컨테이너와 앱을 다시 띄우고 실행합니다.

등급별 가격 차등은 회차 생성 API의 `defaultPrice`로 표현할 수 없어 스크립트가 마지막에
안내하는 SQL로 조정합니다.

## Run Tests

전체 테스트:

```powershell
.\gradlew.bat test
```

성능/동시성 테스트:

```powershell
.\gradlew.bat performanceTest
```

## Production Profile

`prod` 프로필은 저장소의 로컬 DB 비밀번호나 Toss 테스트 키를 사용하지 않는다. DB·Redis·JWT·Toss·CORS
값을 환경변수로 주입해야 하며 Hibernate는 `ddl-auto: validate`로 기존 스키마와 엔티티의 호환성만
확인한다. Flyway 같은 마이그레이션 도구는 실제 운영 배포를 결정할 때 도입한다.

필수 환경변수:

```text
DB_URL, DB_USERNAME, DB_PASSWORD
REDIS_HOST, REDIS_PASSWORD
CORS_ALLOWED_ORIGINS
JWT_SECRET
TOSS_CLIENT_KEY, TOSS_SECRET_KEY, TOSS_SUCCESS_URL, TOSS_FAIL_URL
```

실행 예시:

```bash
SPRING_PROFILES_ACTIVE=prod java -jar build/libs/event-ticketing-0.0.1-SNAPSHOT.jar
```

운영 refresh cookie는 항상 `Secure`이며, Actuator는 기본적으로 `127.0.0.1:9091`에 분리된다.
프록시 또는 모니터링 시스템에서 접근해야 하면 네트워크 접근 통제와 함께 `MANAGEMENT_ADDRESS`,
`MANAGEMENT_PORT`를 명시한다. 운영 DB 스키마는 애플리케이션 시작 전에 별도로 준비되어 있어야 한다.

## Request Examples

API 요청 예시는 IntelliJ HTTP Client 대신 터미널에서 바로 실행할 수 있는 curl 기준으로 `http` 디렉터리에 정리합니다.

```text
http/curl-windows.md
http/curl-macos.md
```

## Frontend API Documentation

화면 연동용 API 문서는 Spring REST Docs 테스트와 Asciidoctor로 생성합니다.

```bash
./gradlew asciidoctor
./gradlew bootRun
```

로컬 프로필로 실행한 뒤 브라우저에서 확인합니다.

```text
http://localhost:8080/api/docs/index.html
```

문서 원본은 `src/docs/asciidoc/index.adoc`, 생성된 HTML은
`build/docs/asciidoc/index.html`에 위치합니다. `/api/docs/**` 리소스 제공은
`local` 프로필에서만 활성화됩니다.

## Load Test

k6 스크립트와 결과 문서는 `k6` 디렉터리에 있습니다.

```text
k6/reservation-hold-contention.js
k6/seat-create-load.js
k6/docs
```

## Documents

- [TODO](docs/todo.md)
- [Payment Flow](docs/payment.md)
- [k6 Load Test](k6/docs/README.md)
- [Seat Hold Benchmark](docs/seat-hold-benchmark.md)
