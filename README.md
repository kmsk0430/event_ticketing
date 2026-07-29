# Event Ticketing

Spring Boot 기반 이벤트 티켓 예매 API 프로젝트입니다.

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
- 회원 정보 수정, 회원 탈퇴
- 공연장 생성
- 공연장 좌석 단건/벌크 생성
- 이벤트 생성
- 이벤트 회차 생성
- 회차별 좌석 자동 생성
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
  controller
  domain
    auth
    event
    member
    payment
    reservation
    scheduleseat
    venue
  dto
  global
```

- `controller`: HTTP API 엔드포인트
- `domain`: 도메인 엔티티, 서비스, 저장소
- `dto`: 요청/응답 DTO
- `global`: 공통 응답, 예외 처리, 보안/JPA 설정

## Domain Overview

- `auth`: 로그인, 토큰 재발급, 로그아웃
- `member`: 회원 생성/조회/수정/탈퇴
- `venue`: 공연장과 공연장 좌석
- `event`: 이벤트와 이벤트 회차
- `scheduleseat`: 회차별 좌석 상태
- `reservation`: 좌석 선점, 예약 확정, 취소, 만료
- `payment`: 결제 준비, 승인, 취소 보상, 실패 이력

## Local Requirements

로컬 기본 프로필은 MariaDB와 Redis를 사용합니다. MariaDB는 Docker Compose로 실행합니다.

```text
MariaDB: jdbc:mariadb://localhost:3306/event_ticketing
Redis:   localhost:6379
```

MariaDB 실행:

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

테스트 프로필은 H2 in-memory DB를 사용하며, 테스트 종료 시 스키마를 정리합니다.
자동화 테스트는 MariaDB 컨테이너 없이도 실행됩니다.

## Run Tests

전체 테스트:

```powershell
.\gradlew.bat test
```

성능/동시성 테스트:

```powershell
.\gradlew.bat performanceTest
```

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
- [k6 Commands](k6/docs/COMMANDS.md)
- [Reservation Hold Results](k6/docs/RESERVATION_HOLD_RESULTS.md)
