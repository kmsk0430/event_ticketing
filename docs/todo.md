# Event Ticketing TODO

이 문서는 완료된 기능과 다음 구현 순서만 관리한다.
결제 정책·상태 전이·복구 설계는 `docs/payment.md`, 사람이 직접 확인할 항목은
`docs/manual-verification.md`에서 관리한다.

## 완료/구현된 사항

### 회원/인증·권한

- 회원 가입, 로그인, 토큰 재발급, 로그아웃
- 회원 정보 수정과 회원 탈퇴
- `USER`/`ADMIN`/`SUPER_ADMIN` 역할과 관리자 세부 권한
- JWT 역할·세부 권한·`tokenVersion` 반영
- 권한 변경과 회원 탈퇴 후 기존 access token 차단
- 기기별 refresh 세션을 통한 다중 기기 로그인
- 선택형 로그인 상태 유지(세션 쿠키/30일 영속 쿠키)
- 현재 기기 로그아웃과 회원 탈퇴 시 전체 기기 세션 폐기
- 일반 사용자는 Redis 탈퇴 차단, 관리자는 DB 상태·역할·`tokenVersion` 확인
- `member.login_id` DB unique 제약과 중복 가입 409 응답
- 내 정보 조회(`GET /members/me`)와 응답 `role` 필드(관리자 화면 분기용)
- 관리자 계정 생성·목록·권한 변경과 감사 로그
- `/admin/**` 및 도메인별 관리자 API 권한 분리

### 이벤트/공연장/좌석

- 공연장과 공연장 좌석 단건·일괄 생성
- 이벤트 생성·목록·상세 조회
- 이벤트 회차 생성·목록·상세 조회
- 회차 생성 시 공연장 좌석 기반 회차 좌석 자동 생성
- 회차 좌석 목록 조회
- 회차 기본 판매가 저장과 서버 기준 결제 금액 검증
- 회차 좌석 구역별·개별 가격 관리(AVAILABLE 좌석만, 감사 로그 포함)

### 예약/좌석 선점

- Redis 기반 좌석 선점
- 조건부 업데이트·비관적 락 기반 비교용 좌석 선점 API
- 비교용 선점 API의 `local`/`test` profile 분리
- 내 예약 목록·상세 조회
- 결제 전 `HOLD` 예약 취소와 `PAYMENT_PENDING` 일반 취소 차단
- 만료된 선점 예약 처리 스케줄러
- 결제 진입 후 hold 만료 경계에서도 승인된 예약 확정
- 예약 확정 DB 커밋 이후 Redis 선점 키 삭제

### 결제/환불·복구

- Toss 결제 준비와 준비 재요청 멱등 처리
- Toss 결제 승인 검증과 승인 재요청 멱등 처리
- 결제 승인 중 예약 `PAYMENT_PENDING` 전환 및 승인 후 예약·좌석 확정
- 확정 완료 `200`과 자동 복구 대기 `202` 응답 분리
- 결제 실패 분류 통합과 transient 확정 실패 자동 복구
- `CONFIRMING`·`APPROVED`·`CANCELING` 장기 체류 자동·수동 복구
- 사용자 환불과 예약 확정 실패 보상 취소
- 환불 재요청 멱등 처리와 결제별 고정 취소 멱등키
- 취소 응답 대조와 timeout 후 PG 조회 기반 결과 종결
- 복구 재시도 백오프·상한·`manualReviewRequired` 처리
- `CANCEL_FAILED -> CANCELING` 관리자 수동 재개
- 복구 대상 30초 lease·UUID token claim과 소유권 검증
- 복구 성공 시 미해결 실패 이력 종결
- H2/MariaDB 복구 claim 동시성 테스트
- PG connect/read 및 DB lock/query/Hikari connection timeout 설정
- 결제 수단·카드 정보 스냅샷과 결제 목록·상세 조회

### 운영/문서

- 결제 복구 대상·실패 이력 관리자 조회와 실행 감사 로그
- `manualReviewRequired` 결제 목록 조회와 단건 PG/로컬 상태 대조(조회 전용)
- `admin`/`user`/`core` 행위자 패키지 분리와 ArchUnit 경계 테스트
- 관리자 생성 API `/admin/**` 경로 통일과 복구 수동 실행 전체 `PAYMENT_RECOVERY_EXECUTE` 적용
- 수동 검토 결제의 관리자 수동 개입 3종(PG 동기화·확정 재시도·최종 수동 환불)과 감사 로그
- 승인·복구·보상 취소·수동 검토 메트릭
- k6 좌석 선점 부하 테스트 스크립트
- 3방식 좌석 선점 비교 측정과 해석 문서(`docs/seat-hold-benchmark.md`)
- Prometheus·Grafana 로컬 모니터링 구성
- 프론트엔드 연동용 REST Docs
- Docker 기반 local MariaDB·Redis, H2 test profile, 로컬 시드 스크립트

## 다음 구현 순서

관리자(공급자) 기능으로 상품 정의를 먼저 완성하고, 그 위에서 정산·운영 채비를 쌓는 순서로 간다.
(상품이 완성돼야 집계·정산의 대상이 생긴다)

1. 프론트 관리자 영역 기반(관리자 가드·레이아웃)과 좌석 가격 관리 화면
2. 관리자 공연장·좌석·이벤트 관리 보강 (수정·비활성화 등 커스터마이징 — 범위는 착수 시 확정)
3. `PaymentLedgerEntry` 승인·환불 원장과 중복 기록 방지
4. 기간·이벤트·회차·결제 수단별 매출 집계
5. 로컬 결제와 Toss 결제의 단건 PG 대사
6. prod profile과 Flyway 또는 Liquibase 마이그레이션 도입
7. Prometheus 알림 규칙 + Alertmanager (원장·대사 지표 포함, 운영 채비 단계에서 6과 함께)
