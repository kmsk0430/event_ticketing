package com.eventticketing.domain.payment;

import com.eventticketing.domain.reservation.Reservation;
import com.eventticketing.domain.reservation.ReservationStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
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

    @Autowired
    private TestEntityManager entityManager;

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

    @DisplayName("승인 복구 조회는 정상 완료 100건이 앞에 있어도 PAYMENT_PENDING 결제를 선택한다")
    @Test
    void findRecoverableApproved_excludesFinalizedBeforeBatchLimit() {
        List<Long> finalized = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            Long reservationId = reservation(true);
            finalized.add(approved("normal-" + index, reservationId, NOW.minusMinutes(10), null, false));
        }
        Long pendingReservationId = reservation(false);
        Long stuck = approved("stuck", pendingReservationId, NOW.minusMinutes(5), null, false);

        List<Long> ids = paymentRepository.findRecoverableApproved(
                        ReservationStatus.PAYMENT_PENDING,
                        AGE_CUTOFF,
                        NOW,
                        PageRequest.of(0, 100))
                .stream().map(Payment::getId).toList();

        assertThat(ids).contains(stuck);
        assertThat(ids).doesNotContainAnyElementsOf(finalized);

        List<Long> adminTargetIds = paymentRepository.findApprovedRecoveryTargets(
                        ReservationStatus.PAYMENT_PENDING,
                        AGE_CUTOFF,
                        PageRequest.of(0, 100))
                .stream().map(Payment::getId).toList();

        assertThat(adminTargetIds).contains(stuck);
        assertThat(adminTargetIds).doesNotContainAnyElementsOf(finalized);
    }

    @DisplayName("수동 검토 목록 조회는 manualReviewRequired 결제만 선택한다")
    @Test
    void findAllByManualReviewRequiredTrue_selectsOnlyManualReview() {
        Long manualReview = approved("mr1", NOW.minusMinutes(5), null, true);
        Long autoRecovery = approved("mr2", NOW.minusMinutes(5), null, false);

        List<Long> ids = paymentRepository.findAllByManualReviewRequiredTrue(PageRequest.of(0, 1000))
                .stream().map(Payment::getId).toList();

        assertThat(ids).contains(manualReview);
        assertThat(ids).doesNotContain(autoRecovery);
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

    private Long approved(
            String key,
            Long reservationId,
            LocalDateTime updatedAt,
            LocalDateTime nextRecoveryAt,
            boolean manualReview
    ) {
        Payment payment = Payment.ready(1L, reservationId, PREFIX + key, 10000L, PaymentProvider.TOSS);
        payment.confirming("key-" + key);
        payment.approve("key-" + key);
        return persist(payment, updatedAt, nextRecoveryAt, manualReview);
    }

    private Long reservation(boolean finalized) {
        Reservation reservation = Reservation.hold(1L, 1L, 1L);
        reservation.paymentPending();
        if (finalized) {
            reservation.confirmPaid();
        }
        entityManager.persistAndFlush(reservation);
        return reservation.getId();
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

    // updatedAt/복구 제어 필드를 결정적으로 세팅한다.
    //
    // 감사(auditing)는 @DataJpaTest 슬라이스에 JpaConfig가 올라오지 않아 꺼져 있을 것 같지만,
    // AuditingEntityListener는 JVM 전역 AspectJ aspect로 주입되기 때문에 같은 JVM에서 앞서
    // @SpringBootTest 컨텍스트가 한 번이라도 뜨면 이 슬라이스에서도 활성화된다.
    // 그 경우 @LastModifiedDate가 심어둔 과거 시각을 현재 시각으로 덮어써 조회 조건이 틀어지므로,
    // 엔티티 리스너를 타지 않는 벌크 update로 updatedAt을 확정한다. (실행 순서와 무관하게 동일한 결과)
    private Long persist(Payment payment, LocalDateTime updatedAt, LocalDateTime nextRecoveryAt, boolean manualReview) {
        ReflectionTestUtils.setField(payment, "manualReviewRequired", manualReview);
        ReflectionTestUtils.setField(payment, "nextRecoveryAt", nextRecoveryAt);
        ReflectionTestUtils.setField(payment, "createdAt", updatedAt);
        ReflectionTestUtils.setField(payment, "updatedAt", updatedAt);

        Long id = paymentRepository.saveAndFlush(payment).getId();

        entityManager.getEntityManager()
                .createQuery("update Payment p set p.updatedAt = :updatedAt where p.id = :id")
                .setParameter("updatedAt", updatedAt)
                .setParameter("id", id)
                .executeUpdate();
        // 벌크 update는 영속성 컨텍스트를 우회하므로, 캐시에 남은 옛 값을 비운다.
        entityManager.clear();

        return id;
    }
}
