package com.eventticketing.core.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 만료된 리프레시 세션 행을 지운다. 로그아웃 없이 버려진 세션(브라우저 종료, 쿠키 삭제)은 행이 남기 때문이다.
 * 만료된 토큰은 JWT 검증에서 이미 거절되므로 이 정리는 정합성이 아니라 테이블 크기를 위한 것이다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshSessionCleanupScheduler {

    private final RefreshSessionRepository refreshSessionRepository;

    @Scheduled(initialDelay = 60_000, fixedDelay = 3_600_000)
    public void deleteExpiredSessions() {
        int deleted = refreshSessionRepository.deleteExpired(LocalDateTime.now());
        if (deleted > 0) {
            log.info("Expired refresh sessions deleted. count={}", deleted);
        }
    }
}
