package com.eventticketing.domain.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    List<Payment> findByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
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
