package com.eventticketing.core.payment;

import com.eventticketing.core.reservation.ReservationStatus;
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
              and (p.recoveryToken is null or p.recoveryLeaseUntil is null or p.recoveryLeaseUntil <= :now)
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

    /**
     * APPROVED 자체는 PG 승인 상태일 뿐 예약 확정 완료 여부를 뜻하지 않는다.
     * 예약이 아직 PAYMENT_PENDING인 결제만 확정 복구 대상으로 제한해, 정상 완료된
     * APPROVED + RESERVED 결제가 배치 한도를 차지하거나 다시 처리되지 않게 한다.
     */
    @Query("""
            select p from Payment p
            where p.status = com.eventticketing.core.payment.PaymentStatus.APPROVED
              and p.manualReviewRequired = false
              and (p.recoveryToken is null or p.recoveryLeaseUntil is null or p.recoveryLeaseUntil <= :now)
              and exists (
                    select r.id from Reservation r
                    where r.id = p.reservationId
                      and r.status = :reservationStatus
                  )
              and (
                    (p.nextRecoveryAt is null and p.updatedAt < :ageCutoff)
                    or (p.nextRecoveryAt is not null and p.nextRecoveryAt <= :now)
                  )
            order by p.updatedAt asc
            """)
    List<Payment> findRecoverableApproved(
            @Param("reservationStatus") ReservationStatus reservationStatus,
            @Param("ageCutoff") LocalDateTime ageCutoff,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    @Query("""
            select p from Payment p
            where p.status = com.eventticketing.core.payment.PaymentStatus.APPROVED
              and p.updatedAt < :updatedAt
              and exists (
                    select r.id from Reservation r
                    where r.id = p.reservationId
                      and r.status = :reservationStatus
                  )
            order by p.updatedAt asc
            """)
    Page<Payment> findApprovedRecoveryTargets(
            @Param("reservationStatus") ReservationStatus reservationStatus,
            @Param("updatedAt") LocalDateTime updatedAt,
            Pageable pageable
    );

    Page<Payment> findAllByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            PaymentStatus status,
            LocalDateTime updatedAt,
            Pageable pageable
    );

    // 자동 복구에서 이탈해 사람 개입을 기다리는 결제. 구조적으로 소수라 별도 인덱스 없이 조회한다.
    Page<Payment> findAllByManualReviewRequiredTrue(Pageable pageable);

    // 상태 전이용 단건 락 조회. 조회 전용 읽기는 기본 findById를 쓴다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findByOrderIdAndMemberId(String orderId, Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findByReservationIdAndStatus(Long reservationId, PaymentStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findFirstByReservationIdAndMemberIdAndStatusInOrderByCreatedAtDesc(
            Long reservationId,
            Long memberId,
            Collection<PaymentStatus> statuses
    );
}
