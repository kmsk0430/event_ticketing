package com.eventticketing.global.config.local;

import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.member.MemberRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.ApplicationArguments;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocalAccountSeederTest {

    @Mock
    private MemberRepository memberRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private ApplicationArguments applicationArguments;

    @InjectMocks
    private LocalAccountSeeder seeder;

    @Test
    void run_missingAccounts_createsSuperAdminAndUser() throws Exception {
        when(memberRepository.findByLoginId(LocalAccountSeeder.SUPER_ADMIN_LOGIN_ID)).thenReturn(Optional.empty());
        when(memberRepository.findByLoginId(LocalAccountSeeder.USER_LOGIN_ID)).thenReturn(Optional.empty());
        when(passwordEncoder.encode(LocalAccountSeeder.PASSWORD)).thenReturn("encoded-password");

        seeder.run(applicationArguments);

        ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
        verify(memberRepository, org.mockito.Mockito.times(2)).save(memberCaptor.capture());
        List<Member> members = memberCaptor.getAllValues();
        assertThat(members).extracting(Member::getLoginId)
                .containsExactly(LocalAccountSeeder.SUPER_ADMIN_LOGIN_ID, LocalAccountSeeder.USER_LOGIN_ID);
        assertThat(members).extracting(Member::getRole)
                .containsExactly(MemberRole.SUPER_ADMIN, MemberRole.USER);
        assertThat(members).extracting(Member::getPassword)
                .containsOnly("encoded-password");
    }

    @Test
    void run_existingAccounts_doesNotOverwriteThem() throws Exception {
        Member superAdmin = Member.createSuperAdmin("existing-admin", "hash", "admin", "0101");
        Member user = Member.create("existing-user", "hash", "user", "0102");
        when(memberRepository.findByLoginId(LocalAccountSeeder.SUPER_ADMIN_LOGIN_ID))
                .thenReturn(Optional.of(superAdmin));
        when(memberRepository.findByLoginId(LocalAccountSeeder.USER_LOGIN_ID))
                .thenReturn(Optional.of(user));

        seeder.run(applicationArguments);

        verify(memberRepository, never()).save(any());
        verify(passwordEncoder, never()).encode(any());
    }
}
