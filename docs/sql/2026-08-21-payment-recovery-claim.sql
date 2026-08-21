-- 운영 적용 순서: 애플리케이션 배포 전에 nullable 컬럼과 조회 인덱스를 먼저 확장한다.
-- MariaDB용 확장 migration. 롤백 시 코드를 먼저 구버전으로 되돌린 뒤 컬럼/인덱스를 제거한다.
ALTER TABLE payment
    ADD COLUMN IF NOT EXISTS recovery_token VARCHAR(36) NULL,
    ADD COLUMN IF NOT EXISTS recovery_lease_until DATETIME(6) NULL;

CREATE INDEX IF NOT EXISTS idx_payment_recovery_claim
    ON payment (status, manual_review_required, recovery_lease_until, next_recovery_at, updated_at);
