package com.eventticketing.domain.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PaymentRepositoryTest {

    // in-memory testdb는 JVM 내 다른 테스트와 공유될 수 있으므로, 심은 id에 대해서만 contains/doesNotContain으로 검증한다.
    private static final String PREFIX = "findRecoverable-";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 11, 10, 0);
    private static final LocalDateTime AGE_CUTOFF = NOW.minusMinutes(1);

    @Autowired
    private PaymentRepository paymentRepository;

    @DisplayName("findRecoverable은 나이 가드·백오프·manualReview 제외·상태 필터를 함께 적용한다")
    @Test
    void findRecoverable_selectsOnlyEligible() {
        // 최초로 멈춘 지 오래(나이 가드 통과) → 선택
        Long oldStuck = canceling("o1", NOW.minusMinutes(5), null, false);
        // 방금 CANCELING(진행 중일 수 있음) → 나이 가드에 걸려 제외
        Long young = canceling("o2", NOW, null, false);
        // 백오프 시각이 지남 → 선택
        Long backoffDue = canceling("o3", NOW, NOW.minusSeconds(1), false);
        // 백오프 중(아직 재시도 시각 전) → 오래됐어도 제외
        Long backoffPending = canceling("o4", NOW.minusMinutes(5), NOW.plusMinutes(10), false);
        // 사람 개입 대기 → 제외
        Long manualReview = canceling("o5", NOW.minusMinutes(5), null, true);
        // 상태가 다름(APPROVED) → CANCELING 조회에서 제외
        Long approvedOld = approved("o6", NOW.minusMinutes(5), null, false);

        List<Long> ids = paymentRepository.findRecoverable(
                        PaymentStatus.CANCELING, AGE_CUTOFF, NOW, PageRequest.of(0, 100))
                .stream().map(Payment::getId).toList();

        assertThat(ids).contains(oldStuck, backoffDue);
        assertThat(ids).doesNotContain(young, backoffPending, manualReview, approvedOld);
    }

    @DisplayName("findRecoverable은 지정한 상태만 조회한다")
    @Test
    void findRecoverable_filtersByStatus() {
        Long confirming = confirming("c1", NOW.minusMinutes(15), null, false);
        Long approved = approved("c2", NOW.minusMinutes(15), null, false);

        List<Long> ids = paymentRepository.findRecoverable(
                        PaymentStatus.CONFIRMING, AGE_CUTOFF, NOW, PageRequest.of(0, 100))
                .stream().map(Payment::getId).toList();

        assertThat(ids).contains(confirming);
        assertThat(ids).doesNotContain(approved);
    }

    private Long confirming(String key, LocalDateTime updatedAt, LocalDateTime nextRecoveryAt, boolean manualReview) {
        Payment payment = ready(key);
        payment.confirming("key-" + key);
        return persist(payment, updatedAt, nextRecoveryAt, manualReview);
    }

    private Long approved(String key, LocalDateTime updatedAt, LocalDateTime nextRecoveryAt, boolean manualReview) {
        Payment payment = ready(key);
        payment.confirming("key-" + key);
        payment.approve("key-" + key);
        return persist(payment, updatedAt, nextRecoveryAt, manualReview);
    }

    private Long canceling(String key, LocalDateTime updatedAt, LocalDateTime nextRecoveryAt, boolean manualReview) {
        Payment payment = ready(key);
        payment.confirming("key-" + key);
        payment.approve("key-" + key);
        payment.canceling(PaymentCancellationType.USER_REFUND);
        return persist(payment, updatedAt, nextRecoveryAt, manualReview);
    }

    private Payment ready(String key) {
        return Payment.ready(1L, 1L, PREFIX + key, 10000L, PaymentProvider.TOSS);
    }

    // 감사(auditing)가 비활성인 @DataJpaTest에서 updatedAt/복구 제어 필드를 결정적으로 세팅한다.
    private Long persist(Payment payment, LocalDateTime updatedAt, LocalDateTime nextRecoveryAt, boolean manualReview) {
        ReflectionTestUtils.setField(payment, "manualReviewRequired", manualReview);
        ReflectionTestUtils.setField(payment, "nextRecoveryAt", nextRecoveryAt);
        ReflectionTestUtils.setField(payment, "createdAt", updatedAt);
        ReflectionTestUtils.setField(payment, "updatedAt", updatedAt);
        return paymentRepository.saveAndFlush(payment).getId();
    }
}
