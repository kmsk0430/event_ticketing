package com.eventticketing.core.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface RefreshSessionRepository extends JpaRepository<RefreshSession, Long> {

    /**
     * 재발급용. 같은 세션의 동시 재발급(여러 탭, 탈취 토큰과 정상 토큰의 경합)을 행 락으로 줄 세워
     * 세대 판정과 세대 넘김이 한 요청씩 이뤄지게 한다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RefreshSession s where s.sessionId = :sessionId")
    Optional<RefreshSession> findBySessionIdForUpdate(@Param("sessionId") String sessionId);

    /** 현재 기기 로그아웃. 다른 기기의 세션은 건드리지 않는다. */
    @Transactional
    @Modifying
    @Query("delete from RefreshSession s where s.memberId = :memberId and s.sessionId = :sessionId")
    int deleteByMemberIdAndSessionId(@Param("memberId") Long memberId, @Param("sessionId") String sessionId);

    /**
     * 회원 탈퇴. 모든 기기의 세션을 지운다. 탈퇴 트랜잭션 안에서 호출되므로 영속성 컨텍스트를 비우지 않는다
     * (clearAutomatically를 켜면 같은 트랜잭션에서 상태를 바꾸는 Member가 분리돼 변경이 유실될 수 있다).
     */
    @Transactional
    @Modifying
    @Query("delete from RefreshSession s where s.memberId = :memberId")
    int deleteByMemberId(@Param("memberId") Long memberId);

    @Transactional
    @Modifying
    @Query("delete from RefreshSession s where s.expiresAt < :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
