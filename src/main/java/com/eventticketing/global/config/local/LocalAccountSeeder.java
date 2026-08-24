package com.eventticketing.global.config.local;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("local")
@RequiredArgsConstructor
public class LocalAccountSeeder implements ApplicationRunner {

    static final String PASSWORD = "1111";
    static final String SUPER_ADMIN_LOGIN_ID = "local_super_admin";
    static final String USER_LOGIN_ID = "local_user";

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        createSuperAdminIfMissing();
        createUserIfMissing();
    }

    private void createSuperAdminIfMissing() {
        if (memberRepository.findByLoginId(SUPER_ADMIN_LOGIN_ID).isPresent()) {
            return;
        }
        memberRepository.save(Member.createSuperAdmin(
                SUPER_ADMIN_LOGIN_ID,
                passwordEncoder.encode(PASSWORD),
                "로컬 최고 관리자",
                "01090000001"
        ));
    }

    private void createUserIfMissing() {
        if (memberRepository.findByLoginId(USER_LOGIN_ID).isPresent()) {
            return;
        }
        memberRepository.save(Member.create(
                USER_LOGIN_ID,
                passwordEncoder.encode(PASSWORD),
                "로컬 일반 사용자",
                "01090000002"
        ));
    }
}
