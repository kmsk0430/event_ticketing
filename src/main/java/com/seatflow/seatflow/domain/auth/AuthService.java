package com.seatflow.seatflow.domain.auth;

import com.seatflow.seatflow.domain.member.Member;
import com.seatflow.seatflow.domain.member.MemberRepository;
import com.seatflow.seatflow.domain.member.MemberStatus;
import com.seatflow.seatflow.dto.auth.AuthToken;
import com.seatflow.seatflow.dto.auth.LoginRequest;
import com.seatflow.seatflow.dto.auth.TokenReissueRequest;
import com.seatflow.seatflow.global.config.security.jwt.JwtProperties;
import com.seatflow.seatflow.global.config.security.jwt.JwtToken;
import com.seatflow.seatflow.global.config.security.jwt.JwtTokenProvider;
import com.seatflow.seatflow.global.config.security.jwt.MemberPrincipal;
import com.seatflow.seatflow.global.config.security.jwt.TokenRedisRepository;
import com.seatflow.seatflow.global.exception.AuthException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
                .orElseThrow(() -> new AuthException("Invalid login id or password."));

        if (!passwordEncoder.matches(request.password(), member.getPassword())) {
            throw new AuthException("Invalid login id or password.");
        }

        JwtToken token = jwtTokenProvider.createToken(member.getId(), member.getLoginId());
        tokenRedisRepository.saveRefreshToken(
                member.getId(),
                token.refreshToken(),
                jwtProperties.refreshTokenExpiration().toMillis()
        );

        return AuthToken.from(token);
    }

    @Transactional(readOnly = true)
    public AuthToken reissue(TokenReissueRequest request) {
        String refreshToken = request.refreshToken();

        if (!jwtTokenProvider.validateToken(refreshToken) || !jwtTokenProvider.isRefreshToken(refreshToken)) {
            throw new AuthException("Invalid refresh token.");
        }

        Long memberId = jwtTokenProvider.getMemberId(refreshToken);
        if (!tokenRedisRepository.matchesRefreshToken(memberId, refreshToken)) {
            throw new AuthException("Invalid refresh token.");
        }

        Member member = memberRepository.findById(memberId)
                .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(() -> new AuthException("Invalid refresh token."));

        JwtToken token = jwtTokenProvider.createToken(member.getId(), member.getLoginId());
        tokenRedisRepository.saveRefreshToken(
                member.getId(),
                token.refreshToken(),
                jwtProperties.refreshTokenExpiration().toMillis()
        );

        return AuthToken.from(token);
    }

    public void logout(MemberPrincipal principal, String accessToken) {
        tokenRedisRepository.deleteRefreshToken(principal.id());
        tokenRedisRepository.blacklistAccessToken(accessToken, jwtTokenProvider.getRemainingMilliseconds(accessToken));
    }
}
