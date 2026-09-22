package com.eventticketing.core.auth;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberStatus;
import com.eventticketing.core.auth.dto.AuthToken;
import com.eventticketing.core.auth.dto.LoginRequest;
import com.eventticketing.core.auth.dto.TokenReissueRequest;
import com.eventticketing.global.config.security.jwt.JwtProperties;
import com.eventticketing.global.config.security.jwt.JwtToken;
import com.eventticketing.global.config.security.jwt.JwtTokenProvider;
import com.eventticketing.global.config.security.jwt.MemberPrincipal;
import com.eventticketing.global.config.security.jwt.TokenRedisRepository;
import com.eventticketing.global.exception.AuthException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final TokenRedisRepository tokenRedisRepository;

    @Transactional(readOnly = true)
    public AuthToken login(LoginRequest request) {
        Member member = memberRepository.findByLoginId(request.loginId())
                .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(() -> new AuthException(ErrorCode.LOGIN_FAILED, "Invalid login id or password."));

        if (!passwordEncoder.matches(request.password(), member.getPassword())) {
            throw new AuthException(ErrorCode.LOGIN_FAILED, "Invalid login id or password.");
        }

        String sessionId = UUID.randomUUID().toString();
        JwtToken token = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion(),
                sessionId, request.rememberMe());
        tokenRedisRepository.saveRefreshToken(
                member.getId(),
                sessionId,
                token.refreshToken(),
                jwtProperties.refreshTokenExpiration().toMillis()
        );

        return AuthToken.from(token);
    }

    @Transactional(readOnly = true)
    public AuthToken reissue(TokenReissueRequest request) {
        String refreshToken = request.refreshToken();

        if (!jwtTokenProvider.validateToken(refreshToken) || !jwtTokenProvider.isRefreshToken(refreshToken)) {
            throw new AuthException(ErrorCode.INVALID_REFRESH_TOKEN, "Invalid refresh token.");
        }

        Long memberId = jwtTokenProvider.getMemberId(refreshToken);
        String sessionId = jwtTokenProvider.getSessionId(refreshToken);
        if (tokenRedisRepository.isMemberRevoked(memberId)
                || !tokenRedisRepository.matchesRefreshToken(memberId, sessionId, refreshToken)) {
            throw new AuthException(ErrorCode.INVALID_REFRESH_TOKEN, "Invalid refresh token.");
        }

        Member member = memberRepository.findById(memberId)
                .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(() -> new AuthException(ErrorCode.INVALID_REFRESH_TOKEN, "Invalid refresh token."));

        JwtToken token = jwtTokenProvider.createToken(
                member.getId(), member.getLoginId(), member.getRole(), member.getPermissions(), member.getTokenVersion(),
                sessionId, jwtTokenProvider.isRememberMe(refreshToken));
        tokenRedisRepository.saveRefreshToken(
                member.getId(),
                sessionId,
                token.refreshToken(),
                jwtProperties.refreshTokenExpiration().toMillis()
        );

        return AuthToken.from(token);
    }

    public void logout(MemberPrincipal principal, String accessToken) {
        tokenRedisRepository.deleteRefreshToken(principal.memberId(), jwtTokenProvider.getSessionId(accessToken));
        tokenRedisRepository.blacklistAccessToken(accessToken, jwtTokenProvider.getRemainingMilliseconds(accessToken));
    }
}
