-- Hibernate ddl-auto=update는 기존 MariaDB 컬럼의 nullable/unique 변경을 보장하지 않는다.
-- 중복 데이터가 없는지 확인한 뒤 local DB에 명시적으로 제약을 적용한다.

SELECT login_id, COUNT(*) AS duplicate_count
FROM member
GROUP BY login_id
HAVING COUNT(*) > 1;

ALTER TABLE member
    MODIFY login_id VARCHAR(255) NOT NULL;

ALTER TABLE member
    ADD UNIQUE INDEX IF NOT EXISTS uk_member_login_id (login_id);
