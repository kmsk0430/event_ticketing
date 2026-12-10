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

    /**
     * 인증 필터용. 액세스 토큰의 세션이 살아 있는지와 회원의 현재 상태를 조회 한 번으로 가져온다.
     * 로그아웃·탈퇴·리프레시 토큰 재사용 감지는 모두 세션 행을 지우므로, 행이 없으면 결과도 없다.
     * 인증이 필요한 모든 요청이 지나는 경로라 트랜잭션을 열지 않고 조회문 하나만 실행한다.
     */
    @Query("""
            select new com.eventticketing.core.auth.SessionMember(m.status, m.role, m.tokenVersion)
            from RefreshSession s join Member m on m.id = s.memberId
            where s.sessionId = :sessionId and s.memberId = :memberId
            """)
    Optional<SessionMember> findSessionMember(@Param("sessionId") String sessionId, @Param("memberId") Long memberId);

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
