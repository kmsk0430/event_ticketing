package com.eventticketing.global.config.security.jwt;

import com.eventticketing.domain.member.Member;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

public record MemberPrincipal(
        Long memberId,
        String loginId,
        String password,
        Collection<? extends GrantedAuthority> authorities
) implements UserDetails {

    public static MemberPrincipal from(Member member) {
        List<SimpleGrantedAuthority> authorities = Stream.concat(
                        Stream.of("ROLE_" + member.getRole().name()),
                        member.getPermissions().stream().map(Enum::name)
                )
                .map(SimpleGrantedAuthority::new)
                .toList();
        return new MemberPrincipal(
                member.getId(),
                member.getLoginId(),
                member.getPassword(),
                authorities
        );
    }

    @Override
    public String getUsername() {
        return loginId;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
