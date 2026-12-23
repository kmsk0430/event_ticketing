# Event Ticketing

한 회차에서 1~10석을 함께 선점하고 결제·확정·환불하는 Spring Boot 기반 티켓 예매 API입니다.
같은 좌석에 요청이 몰릴 때의 **DB 커넥션 경합**과 결제 승인 후 예약 확정에 실패했을 때의 **복구 절차**를 다룹니다.

[로컬 실행](#local-setup) · [API 문서](#api-documentation) · [선점 실험](docs/seat-hold-benchmark.md) · [결제 상태 전이](docs/payment.md)

## 좌석 선점과 DB 커넥션 경합

동일 좌석에 대한 요청을 Redis, DB 조건부 UPDATE, 비관적 락으로 처리하고 k6로 비교했습니다.
기본 예매 API는 Redis를 사용하며, DB 방식 두 가지는 `local`과 `test` 프로필에서 비교할 수 있습니다.

초기 Redis 구현에서는 선점에 실패할 요청도 트랜잭션을 시작하면서 DB 커넥션을 점유했습니다.
Redis의 `SETNX`를 트랜잭션 앞으로 옮겨 선점 키를 확보한 요청만 예약 트랜잭션을 시작하도록 변경했습니다.

| 동일 좌석 1개 · 로컬 k6 15,000 VU | 변경 전 | 변경 후 |
| --- | ---: | ---: |
| 응답 시간 p95 | 8.0초 | 4.8초 |
| 사용 중인 DB 커넥션 수 최댓값 | 50 | 1 |
| 커넥션 대기 스레드 수 최댓값 | 875 | 0 |
| 예상 범위를 벗어난 응답 비율 | 1.5% | 0.95% |

[벤치마크 2부](docs/seat-hold-benchmark.md)의 변경 전후 측정값입니다. 정상적인 좌석 충돌 응답도 포함하며,
부하 생성기와 서버가 한 기기에서 실행됐습니다. 이후 인증 단계에 DB 세션 조회가 추가됐고,
현재 인증 방식으로는 같은 실험을 다시 측정하지 않았습니다.

## 결제 승인과 예약 복구

결제 준비와 승인 요청을 멱등하게 처리합니다. 승인 중에는 예약을 `PAYMENT_PENDING`으로 전환하고,
확정 완료(`200`)와 복구 대기(`202`)를 구분합니다.

| 실패 상황 | 처리 방식 |
| --- | --- |
| PG 승인 요청이 시간 초과되어 결과가 불분명함 | PG 처리 결과를 다시 조회해 승인 여부 확인 |
| 승인 후 일시적인 DB 오류로 예약 확정 실패 | 승인 상태를 유지하고 즉시 재시도 후 필요하면 스케줄러로 복구 |
| 승인 후 예약 확정이 영구적으로 불가능함 | PG 승인 건을 보상 취소하고 미해결 건은 관리자 복구 대상으로 관리 |

[결제·환불 정책](docs/payment.md) · [취소 실패 복구](docs/payment-cancellation-recovery.md) · [복구 감사 기록](docs/payment-recovery-audit.md)

## 주요 기능과 기술

- **회원과 권한** — JWT 인증, 기기별 세션 관리, 관리자 세부 권한
- **공연과 좌석** — 공연장 좌석 일괄 편집, 회차별 좌석 생성, 구역별·개별 가격 설정
- **예약** — 다중 좌석 일괄 선점, 만료 자동 처리, 소유권 토큰을 비교해 Redis 키 삭제
- **결제와 운영** — Toss Payments 테스트 API 연동, 전체 환불, 결제 원장 조회와 대사

Java 17 · Spring Boot 3.5 · Spring Security · Spring Data JPA · MariaDB · Redis

JUnit 5 · Mockito · H2 · ArchUnit · Spring REST Docs · k6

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

## Local Setup

JDK 17과 Docker Compose가 필요합니다. 저장소 루트에서 MariaDB(3306)와 Redis(6379)를 시작한 뒤
두 서비스가 연결을 받을 수 있게 되면 애플리케이션을 실행합니다.

```bash
docker compose -f docker-compose.db.yml up -d
./gradlew bootRun
```

기본 프로필은 `local`입니다. 다른 터미널에서 공개 이벤트 목록을 조회해 기동을 확인합니다.

```bash
curl 'http://localhost:8080/api/events?page=0&size=1'
```

앱이 시작될 때 아래 로컬 전용 계정이 없으면 생성합니다.

| 역할 | 로그인 ID | 비밀번호 |
| --- | --- | --- |
| 최고 관리자 | `local_super_admin` | `1111` |
| 일반 사용자 | `local_user` | `1111` |

종료할 때는 앱을 중지하고 `docker compose -f docker-compose.db.yml down`을 실행합니다.
MariaDB와 Redis 데이터는 Docker 볼륨에 유지됩니다.

## Seed Data

수동 테스트용 시드 데이터를 넣습니다. 앱이 실행 중이어야 합니다.

```bash
SEED_ADMIN_LOGIN_ID=local_super_admin SEED_ADMIN_PASSWORD=1111 python3 scripts/seed-local.py
```

생성되는 데이터:

```text
회원 5명 (test1~test5, 비밀번호 1111)
공연장 1개 (서울월드컵경기장 축소판)
  4스탠드(W/E/N/S) x 2층 x 4구역 = 32구역, 구역당 8열 x 20석 = 5,120석
이벤트 2개, 회차 5개 (회차마다 좌석 5,120석 자동 생성)
```

이미 이벤트가 있으면 중복 생성을 막기 위해 중단합니다.
기본 가격은 전 좌석에 동일하게 적용됩니다. 등급별 가격을 설정하려면 관리자 가격 변경 API를 사용합니다.

## Run Tests

기본 테스트는 H2와 테스트 대역을 사용하므로 MariaDB·Redis 컨테이너나 실제 PG 연결이 필요 없습니다.
성능·동시성 태그가 붙은 테스트는 별도 작업으로 실행합니다.

```bash
./gradlew test
./gradlew performanceTest
```

Windows에서는 `./gradlew` 대신 `.\gradlew.bat`을 사용합니다.
실행 중인 서버에 부하를 주는 k6 실험은 [실행 가이드](k6/docs/README.md)를 참고하세요.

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

## API Documentation

curl 요청 예시를 [macOS](http/curl-macos.md)와 [Windows](http/curl-windows.md)용으로 제공합니다.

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

## 관련 문서

- [관리자 권한](docs/admin-authorization.md) · [오류 코드](docs/error-codes.md)
- [예매 E2E 검증](docs/booking-e2e.md) · [모니터링 가이드](docs/monitoring-guide.md)
- [프로젝트 진행 상황과 남은 과제](docs/todo.md)
