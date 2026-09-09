-- 운영 적용 순서: 애플리케이션 배포 전에 nullable 컬럼을 먼저 추가한다. (prod는 ddl-auto validate라 컬럼이 없으면 기동 실패)
-- 기존 행은 NULL로 남는다. NULL 토큰 예약의 해제는 Redis 키 삭제를 건너뛰고 TTL(5분)에 맡기므로
-- 배포 직후 5분 안에 취소된 좌석은 남은 TTL 동안 Redis 선점이 막힐 수 있다. 수용한다.
-- 롤백 시 코드를 먼저 구버전으로 되돌린 뒤 컬럼을 제거한다.
ALTER TABLE reservation
    ADD COLUMN IF NOT EXISTS hold_token VARCHAR(36) NULL;
