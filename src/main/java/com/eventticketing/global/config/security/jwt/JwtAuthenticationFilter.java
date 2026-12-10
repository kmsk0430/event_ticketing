package com.eventticketing.global.config.security.jwt;

import com.eventticketing.core.auth.RefreshSessionRepository;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.core.member.MemberRole;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshSessionRepository refreshSessionRepository;

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        String token = resolveToken(request);

        if (token != null) {
            try {
                if (jwtTokenProvider.validateToken(token) && jwtTokenProvider.isAccessToken(token)
                        && isCurrentMemberAllowed(token)) {
                    Authentication authentication = jwtTokenProvider.getAuthentication(token);
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (RuntimeException exception) {
                // 형식·서명·만료 오류는 validateToken이 false로 걸러낸다. 여기까지 온 예외는 세션 조회 실패 같은
                // 서버 쪽 문제이므로 인증하지 않은 요청으로 처리하되 원인을 기록한다.
                log.error("Access token check failed. Request is treated as unauthenticated. cause={}", exception.toString());
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 액세스 토큰의 세션과 회원 상태를 DB에서 확인한다. 로그아웃·탈퇴·리프레시 토큰 재사용 감지는 세션 행을
     * 지우므로 행이 없으면 그 세션에서 나간 액세스 토큰도 받지 않는다. 판정의 원본이 DB라 Redis 상태와 무관하다.
     * 회원 상태를 함께 보는 이유는 탈퇴와 동시에 진행된 로그인이 세션 행을 남길 수 있기 때문이다.
     * 관리자는 역할·권한 변경 전에 발급된 토큰도 막아야 하므로 역할과 tokenVersion까지 대조한다.
     */
    private boolean isCurrentMemberAllowed(String token) {
        String sessionId = jwtTokenProvider.getSessionId(token);
        if (sessionId == null) {
            return false;
        }

        MemberRole role = jwtTokenProvider.getRole(token);
        long tokenVersion = jwtTokenProvider.getTokenVersion(token);
        return refreshSessionRepository.findSessionMember(sessionId, jwtTokenProvider.getMemberId(token))
                .filter(member -> member.status() == MemberStatus.ACTIVE)
                .filter(member -> role == MemberRole.USER
                        || (member.role() == role && member.tokenVersion() == tokenVersion))
                .isPresent();
    }

    private String resolveToken(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }

        return authorization.substring(BEARER_PREFIX.length());
    }
}
