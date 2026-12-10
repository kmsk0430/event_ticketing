-- prod(ddl-auto=validate): 새 애플리케이션 배포 전에 적용한다. 테이블이 없으면 기동에 실패한다.
-- 리프레시 세션의 저장 위치를 Redis에서 DB로 옮긴다. 기기(로그인)마다 한 행이고 재발급으로 세대가 넘어갈 때
-- 같은 행을 갱신한다. 토큰 자체는 저장하지 않는다. 리프레시 토큰(JWT)의 refreshGeneration 클레임을
-- generation과 비교해 현재 세대(유효), 직전 세대(rotated_at 기준 10초만 유효), 그 이전(재사용 → 행 삭제)을 가린다.
-- 기존 Redis 세션은 옮기지 않는다(백필 없음). 배포 전에 로그인한 사용자는 다음 재발급(새로고침 또는
-- access token 만료 시점)이 거절되어 한 번 다시 로그인해야 한다.
-- Redis의 auth:refresh:*, auth:sessions:* 키는 더 이상 읽거나 지우지 않는다. TTL(최대 30일)로 사라진다.
-- 2026-12-10부터 access token도 이 테이블의 세션 행으로 판정한다(Redis의 auth:blacklist:*, auth:revoked-member:*
-- 키는 쓰지 않으며 TTL 최대 30분으로 사라진다). 따라서 이 테이블 도입 전에 발급된 access token은 만료를
-- 기다리지 않고 다음 요청에서 바로 거절된다.
-- 롤백: 코드를 구버전으로 되돌리면 구버전은 Redis만 본다. 신버전에서 로그인한 세션은 Redis에 없으므로
-- 롤백 시에도 재로그인이 필요하다. 테이블은 구버전이 쓰지 않으므로 남겨 두거나 코드 롤백 뒤 제거한다.
CREATE TABLE IF NOT EXISTS refresh_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    member_id BIGINT NOT NULL,
    session_id VARCHAR(36) NOT NULL,
    generation BIGINT NOT NULL,
    rotated_at DATETIME(6) NULL,
    expires_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_session_session_id UNIQUE (session_id),
    INDEX idx_refresh_session_member_id (member_id),
    INDEX idx_refresh_session_expires_at (expires_at)
);
