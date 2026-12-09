package com.eventticketing.core.auth;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 기기(로그인) 하나의 리프레시 세션. 로그인마다 한 행을 만들고, 재발급으로 세대가 넘어갈 때 같은 행을 갱신한다.
 *
 * <p>토큰 자체는 저장하지 않는다. 리프레시 토큰(JWT)에 세대 번호를 넣어 서명하고, 이 행에는 세션의 현재 세대와
 * 그 세대로 넘어간 시각만 둔다. 토큰은 서명 키 없이는 만들 수 없으므로 DB가 유출돼도 재발급에 쓸 값이 없다.
 *
 * <p>판정 규칙(유예 시간은 세대가 넘어간 시각 rotatedAt 기준):
 * <ul>
 *   <li>현재 세대 토큰: 유효. 유예 시간이 지났으면 다음 세대로 넘기고, 유예 중이면 같은 세대로 한 번 더 발급한다.</li>
 *   <li>직전 세대 토큰: 유예 시간 안에서만 유효하며 현재 세대로 발급한다. 재발급 응답을 받지 못했거나 여러 탭이
 *       같은 쿠키로 동시에 요청한 경우다.</li>
 *   <li>그 밖(유예가 지난 직전 세대, 더 오래된 세대): 이미 교체된 토큰의 재사용이므로 세션을 폐기한다.</li>
 * </ul>
 * 같은 세대의 토큰을 여러 장 인정하는 이유는, 여러 탭이 동시에 재발급하면 각 탭이 서로 다른 새 토큰을 받고
 * 브라우저 쿠키에는 그중 하나만 남기 때문이다. 어느 것이 남아도 유효해야 한다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        uniqueConstraints = @UniqueConstraint(name = "uk_refresh_session_session_id", columnNames = "session_id"),
        indexes = {
                @Index(name = "idx_refresh_session_member_id", columnList = "member_id"),
                @Index(name = "idx_refresh_session_expires_at", columnList = "expires_at")
        })
public class RefreshSession extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    /** 토큰의 sessionId 클레임. 재발급으로 토큰이 바뀌어도 로그아웃할 때까지 유지된다. */
    @Column(nullable = false, length = 36)
    private String sessionId;

    /** 지금 유효한 리프레시 토큰의 세대. 로그인 때 0이다. */
    @Column(nullable = false)
    private long generation;

    /** 현재 세대로 넘어간 시각. 직전 세대 유예와 같은 세대 재발급의 기준점이다. 넘어간 적이 없으면 null. */
    private LocalDateTime rotatedAt;

    /** 마지막으로 발급한 토큰의 만료 시각. 만료된 행을 정리하는 기준으로만 쓴다(만료 판정은 JWT 검증이 한다). */
    @Column(nullable = false)
    private LocalDateTime expiresAt;

    public static RefreshSession start(Long memberId, String sessionId, LocalDateTime expiresAt) {
        RefreshSession session = new RefreshSession();
        session.memberId = memberId;
        session.sessionId = sessionId;
        session.generation = 0;
        session.expiresAt = expiresAt;
        return session;
    }

    /** 이미 교체돼 더는 받지 않는 세대의 토큰인지 본다. true면 호출자가 세션을 폐기한다. */
    public boolean isReuse(long tokenGeneration, LocalDateTime now, Duration grace) {
        if (tokenGeneration == generation) {
            return false;
        }
        return !(tokenGeneration == generation - 1 && isWithinGrace(now, grace));
    }

    /**
     * 재발급할 토큰의 세대를 정해 반환한다. {@link #isReuse}가 false인 토큰에만 호출한다.
     * 현재 세대 토큰이 유예 시간 밖에서 오면 다음 세대로 넘어가고, 그 외(유예 중인 현재·직전 세대)는 세대를
     * 유지한다. 유예 중에 세대를 또 넘기면 같은 순간 다른 탭이 받은 토큰이 직전 세대도 아니게 되어 폐기된다.
     */
    public long issue(long tokenGeneration, LocalDateTime now, Duration grace, LocalDateTime expiresAt) {
        if (tokenGeneration == generation && !isWithinGrace(now, grace)) {
            this.generation++;
            this.rotatedAt = now;
        }
        this.expiresAt = expiresAt;
        return generation;
    }

    private boolean isWithinGrace(LocalDateTime now, Duration grace) {
        return rotatedAt != null && !now.isAfter(rotatedAt.plus(grace));
    }
}
