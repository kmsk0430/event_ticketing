package com.seatflow.seatflow.global.config.security.jwt;

import io.jsonwebtoken.Claims;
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

    public boolean validateToken(String token) {
        parseClaims(token);
        return true;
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
