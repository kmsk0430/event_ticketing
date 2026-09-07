package com.eventticketing.core.payment.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PaymentLedgerEntryRepository extends JpaRepository<PaymentLedgerEntry, Long> {

    Optional<PaymentLedgerEntry> findByPaymentIdAndEntryType(Long paymentId, PaymentLedgerEntryType entryType);

    Page<PaymentLedgerEntry> findAllByEntryType(PaymentLedgerEntryType entryType, Pageable pageable);

    @Query("""
            select
                coalesce(sum(case when l.entryType = :approval then l.amount else 0 end), 0) as approvalAmount,
                coalesce(sum(case when l.entryType = :refund then l.amount else 0 end), 0) as refundAmount,
                coalesce(sum(case when l.entryType = :approval then 1 else 0 end), 0) as approvalCount,
                coalesce(sum(case when l.entryType = :refund then 1 else 0 end), 0) as refundCount
            from PaymentLedgerEntry l
            where l.createdAt >= :from and l.createdAt < :toExclusive
            """)
    SalesTotalProjection summarize(
            @Param("from") LocalDateTime from,
            @Param("toExclusive") LocalDateTime toExclusive,
            @Param("approval") PaymentLedgerEntryType approval,
            @Param("refund") PaymentLedgerEntryType refund
    );

    @Query("""
            select
                e.id as eventId,
                e.title as eventTitle,
                sum(case when l.entryType = :approval then l.amount else 0 end) as approvalAmount,
                sum(case when l.entryType = :refund then l.amount else 0 end) as refundAmount,
                sum(case when l.entryType = :approval then 1 else 0 end) as approvalCount,
                sum(case when l.entryType = :refund then 1 else 0 end) as refundCount
            from PaymentLedgerEntry l
            join Reservation r on r.id = l.reservationId
            join EventSchedule s on s.id = r.scheduleId
            join Event e on e.id = s.eventId
            where l.createdAt >= :from and l.createdAt < :toExclusive
            group by e.id, e.title
            order by e.id
            """)
    List<EventSalesProjection> summarizeByEvent(
            @Param("from") LocalDateTime from,
            @Param("toExclusive") LocalDateTime toExclusive,
            @Param("approval") PaymentLedgerEntryType approval,
            @Param("refund") PaymentLedgerEntryType refund
    );

    @Query("""
            select
                s.id as scheduleId,
                e.id as eventId,
                e.title as eventTitle,
                s.startsAt as startsAt,
                sum(case when l.entryType = :approval then l.amount else 0 end) as approvalAmount,
                sum(case when l.entryType = :refund then l.amount else 0 end) as refundAmount,
                sum(case when l.entryType = :approval then 1 else 0 end) as approvalCount,
                sum(case when l.entryType = :refund then 1 else 0 end) as refundCount
            from PaymentLedgerEntry l
            join Reservation r on r.id = l.reservationId
            join EventSchedule s on s.id = r.scheduleId
            join Event e on e.id = s.eventId
            where l.createdAt >= :from and l.createdAt < :toExclusive
            group by s.id, e.id, e.title, s.startsAt
            order by s.startsAt, s.id
            """)
    List<ScheduleSalesProjection> summarizeBySchedule(
            @Param("from") LocalDateTime from,
            @Param("toExclusive") LocalDateTime toExclusive,
            @Param("approval") PaymentLedgerEntryType approval,
            @Param("refund") PaymentLedgerEntryType refund
    );

    @Query("""
            select
                l.provider as provider,
                coalesce(l.method, 'UNKNOWN') as paymentMethod,
                sum(case when l.entryType = :approval then l.amount else 0 end) as approvalAmount,
                sum(case when l.entryType = :refund then l.amount else 0 end) as refundAmount,
                sum(case when l.entryType = :approval then 1 else 0 end) as approvalCount,
                sum(case when l.entryType = :refund then 1 else 0 end) as refundCount
            from PaymentLedgerEntry l
            where l.createdAt >= :from and l.createdAt < :toExclusive
            group by l.provider, coalesce(l.method, 'UNKNOWN')
            order by l.provider, coalesce(l.method, 'UNKNOWN')
            """)
    List<PaymentMethodSalesProjection> summarizeByPaymentMethod(
            @Param("from") LocalDateTime from,
            @Param("toExclusive") LocalDateTime toExclusive,
            @Param("approval") PaymentLedgerEntryType approval,
            @Param("refund") PaymentLedgerEntryType refund
    );
}
