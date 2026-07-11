package com.eventticketing.domain.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    boolean existsByReservationIdAndStatusIn(Long reservationId, Collection<PaymentStatus> statuses);

    List<Payment> findAllByReservationIdAndStatusIn(Long reservationId, Collection<PaymentStatus> statuses);

    Page<Payment> findAllByMemberId(Long memberId, Pageable pageable);

    Optional<Payment> findByIdAndMemberId(Long id, Long memberId);

    /**
     * 복구 스케줄러가 집을 결제를 고른다.
     * - manualReviewRequired 건은 사람 개입 대기이므로 제외한다.
     * - 최초로 멈춘 건(nextRecoveryAt IS NULL)은 나이 가드(updatedAt < ageCutoff)로만 집어
     *   진행 중인 정상 흐름을 오인해 건드리지 않는다.
     * - 한 번 복구 시도했던 건은 백오프 시각(nextRecoveryAt <= now)이 지나야 다시 집는다.
     */
    @Query("""
            select p from Payment p
            where p.status = :status
              and p.manualReviewRequired = false
              and (
                    (p.nextRecoveryAt is null and p.updatedAt < :ageCutoff)
                    or (p.nextRecoveryAt is not null and p.nextRecoveryAt <= :now)
                  )
            order by p.updatedAt asc
            """)
    List<Payment> findRecoverable(
            @Param("status") PaymentStatus status,
            @Param("ageCutoff") LocalDateTime ageCutoff,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    Page<Payment> findAllByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            PaymentStatus status,
            LocalDateTime updatedAt,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findByOrderIdAndMemberId(String orderId, Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findByReservationIdAndStatus(Long reservationId, PaymentStatus status);
}
