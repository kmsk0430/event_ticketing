package com.eventticketing.global.config.security.jwt;

import io.jsonwebtoken.Claims;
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
import java.util.List;

@Component
public class JwtTokenProvider {

    private static final String MEMBER_ID_CLAIM = "memberId";
    private static final String TOKEN_TYPE_CLAIM = "tokenType";
    private static final String ACCESS_TOKEN_TYPE = "access";
    private static final String REFRESH_TOKEN_TYPE = "refresh";

    private final JwtProperties jwtProperties;
    private final SecretKey secretKey;

    public JwtTokenProvider(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.secretKey = Keys.hmacShaKeyFor(jwtProperties.secret().getBytes(StandardCharsets.UTF_8));
    }

    public JwtToken createToken(Long memberId, String loginId) {
        Instant now = Instant.now();
        Instant accessTokenExpiresAt = now.plus(jwtProperties.accessTokenExpiration());

        String accessToken = createToken(memberId, loginId, ACCESS_TOKEN_TYPE, now, accessTokenExpiresAt);
        String refreshToken = createToken(
                memberId,
                loginId,
                REFRESH_TOKEN_TYPE,
                now,
                now.plus(jwtProperties.refreshTokenExpiration())
        );

        return new JwtToken(accessToken, refreshToken, accessTokenExpiresAt.toEpochMilli());
    }

    public Authentication getAuthentication(String token) {
        Claims claims = parseClaims(token);
        validateTokenType(claims, ACCESS_TOKEN_TYPE);

        MemberPrincipal principal = new MemberPrincipal(
                claims.get(MEMBER_ID_CLAIM, Long.class),
                claims.getSubject(),
                "",
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        return new UsernamePasswordAuthenticationToken(principal, token, principal.getAuthorities());
    }

    public String getLoginId(String token) {
        return parseClaims(token).getSubject();
    }

    public Long getMemberId(String token) {
        return parseClaims(token).get(MEMBER_ID_CLAIM, Long.class);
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

    private String createToken(Long memberId, String loginId, String tokenType, Instant issuedAt, Instant expiresAt) {
        return Jwts.builder()
                .subject(loginId)
                .claim(MEMBER_ID_CLAIM, memberId)
                .claim(TOKEN_TYPE_CLAIM, tokenType)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey)
                .compact();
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
