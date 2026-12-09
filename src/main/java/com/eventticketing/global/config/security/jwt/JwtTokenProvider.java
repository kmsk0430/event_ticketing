package com.eventticketing.global.config.security.jwt;

import com.eventticketing.core.member.AdminPermission;
import com.eventticketing.core.member.MemberRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class JwtTokenProvider {

    private static final String MEMBER_ID_CLAIM = "memberId";
    private static final String ROLE_CLAIM = "role";
    private static final String PERMISSIONS_CLAIM = "permissions";
    private static final String TOKEN_VERSION_CLAIM = "tokenVersion";
    private static final String TOKEN_TYPE_CLAIM = "tokenType";
    private static final String SESSION_ID_CLAIM = "sessionId";
    private static final String REMEMBER_ME_CLAIM = "rememberMe";
    private static final String REFRESH_GENERATION_CLAIM = "refreshGeneration";
    private static final String ACCESS_TOKEN_TYPE = "access";
    private static final String REFRESH_TOKEN_TYPE = "refresh";

    private final JwtProperties jwtProperties;
    private final SecretKey secretKey;

    public JwtTokenProvider(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.secretKey = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public JwtToken createToken(
            Long memberId,
            String loginId,
            MemberRole role,
            Set<AdminPermission> permissions,
            long tokenVersion
    ) {
        return createToken(memberId, loginId, role, permissions, tokenVersion, UUID.randomUUID().toString(), false);
    }

    public JwtToken createToken(
            Long memberId,
            String loginId,
            MemberRole role,
            Set<AdminPermission> permissions,
            long tokenVersion,
            String sessionId,
            boolean rememberMe
    ) {
        return createToken(memberId, loginId, role, permissions, tokenVersion, sessionId, rememberMe, 0L);
    }

    /**
     * @param refreshGeneration 리프레시 토큰에 넣는 세션 세대. 서버의 세션 행(refresh_session.generation)과 비교해
     *                          현재 토큰인지, 방금 교체된 직전 세대인지, 이미 폐기된 세대인지 판정한다.
     */
    public JwtToken createToken(
            Long memberId,
            String loginId,
            MemberRole role,
            Set<AdminPermission> permissions,
            long tokenVersion,
            String sessionId,
            boolean rememberMe,
            long refreshGeneration
    ) {
        Instant now = Instant.now();
        Instant accessTokenExpiresAt = now.plus(jwtProperties.accessTokenExpiration());

        String accessToken = createToken(
                memberId, loginId, role, permissions, tokenVersion, sessionId, rememberMe,
                ACCESS_TOKEN_TYPE, null, now, accessTokenExpiresAt);
        String refreshToken = createToken(
                memberId,
                loginId,
                role,
                permissions,
                tokenVersion,
                sessionId,
                rememberMe,
                REFRESH_TOKEN_TYPE,
                refreshGeneration,
                now,
                now.plus(jwtProperties.refreshTokenExpiration())
        );

        return new JwtToken(accessToken, refreshToken, accessTokenExpiresAt.toEpochMilli(), rememberMe);
    }

    public Authentication getAuthentication(String token) {
        Claims claims = parseClaims(token);
        validateTokenType(claims, ACCESS_TOKEN_TYPE);
        MemberRole role = MemberRole.valueOf(claims.get(ROLE_CLAIM, String.class));
        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + role.name()));
        getPermissions(claims).stream()
                .map(permission -> new SimpleGrantedAuthority(permission.name()))
                .forEach(authorities::add);

        MemberPrincipal principal = new MemberPrincipal(
                claims.get(MEMBER_ID_CLAIM, Long.class),
                claims.getSubject(),
                "",
                authorities
        );

        return new UsernamePasswordAuthenticationToken(principal, token, principal.getAuthorities());
    }

    public String getLoginId(String token) {
        return parseClaims(token).getSubject();
    }

    public Long getMemberId(String token) {
        return parseClaims(token).get(MEMBER_ID_CLAIM, Long.class);
    }

    public long getTokenVersion(String token) {
        return parseClaims(token).get(TOKEN_VERSION_CLAIM, Long.class);
    }

    public MemberRole getRole(String token) {
        return MemberRole.valueOf(parseClaims(token).get(ROLE_CLAIM, String.class));
    }

    public String getSessionId(String token) {
        return parseClaims(token).get(SESSION_ID_CLAIM, String.class);
    }

    /** 리프레시 토큰의 세션 세대. 세대 도입 이전에 발급된 토큰이면 null이다. */
    public Long getRefreshGeneration(String token) {
        return parseClaims(token).get(REFRESH_GENERATION_CLAIM, Long.class);
    }

    public boolean isRememberMe(String token) {
        return Boolean.TRUE.equals(parseClaims(token).get(REMEMBER_ME_CLAIM, Boolean.class));
    }

    public long getRemainingMilliseconds(String token) {
        long expirationTime = parseClaims(token).getExpiration().getTime();
        return Math.max(expirationTime - System.currentTimeMillis(), 0);
    }

    public boolean isAccessToken(String token) {
        return ACCESS_TOKEN_TYPE.equals(parseClaims(token).get(TOKEN_TYPE_CLAIM, String.class));
    }

    public boolean isRefreshToken(String token) {
        return REFRESH_TOKEN_TYPE.equals(parseClaims(token).get(TOKEN_TYPE_CLAIM, String.class));
    }

    /**
     * 토큰이 우리가 서명한 유효한 JWT인지 확인한다.
     *
     * <p>만료·서명 불일치·형식 오류는 모두 "유효하지 않음"이므로 예외를 흘려보내지 않고 false로 답한다.
     * 예외가 그대로 올라가면 호출자가 인증 실패를 서버 오류로 처리하게 된다.
     * (`/auth/reissue`가 만료된 refresh token에 500을 반환하던 원인)
     */
    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    private String createToken(
            Long memberId,
            String loginId,
            MemberRole role,
            Set<AdminPermission> permissions,
            long tokenVersion,
            String sessionId,
            boolean rememberMe,
            String tokenType,
            Long refreshGeneration,
            Instant issuedAt,
            Instant expiresAt
    ) {
        // iat·exp는 초 단위라 같은 세션에서 같은 초에 만든 토큰은 내용이 같아진다. 발급마다 다른 토큰이
        // 나가도록 고유 ID(jti)를 넣는다.
        JwtBuilder builder = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(loginId)
                .claim(MEMBER_ID_CLAIM, memberId)
                .claim(ROLE_CLAIM, role.name())
                .claim(PERMISSIONS_CLAIM, permissions.stream().map(Enum::name).sorted().toList())
                .claim(TOKEN_VERSION_CLAIM, tokenVersion)
                .claim(SESSION_ID_CLAIM, sessionId)
                .claim(REMEMBER_ME_CLAIM, rememberMe)
                .claim(TOKEN_TYPE_CLAIM, tokenType)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt));
        if (refreshGeneration != null) {
            builder.claim(REFRESH_GENERATION_CLAIM, refreshGeneration);
        }
        return builder.signWith(secretKey).compact();
    }

    private Set<AdminPermission> getPermissions(Claims claims) {
        List<?> values = claims.get(PERMISSIONS_CLAIM, List.class);
        if (values == null) {
            throw new IllegalArgumentException("Permissions claim is required.");
        }
        return values.stream()
                .map(String::valueOf)
                .map(AdminPermission::valueOf)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private void validateTokenType(Claims claims, String expectedTokenType) {
        String tokenType = claims.get(TOKEN_TYPE_CLAIM, String.class);
        if (!expectedTokenType.equals(tokenType)) {
            throw new IllegalArgumentException("Invalid token type.");
        }
    }
}
