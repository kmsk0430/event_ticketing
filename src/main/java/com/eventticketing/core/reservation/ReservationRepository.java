package com.eventticketing.core.reservation;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Collection;

@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id and r.memberId = :memberId")
    Optional<Reservation> findByIdAndMemberIdForUpdate(
            @Param("id") Long id,
            @Param("memberId") Long memberId
    );

    Optional<Reservation> findByIdAndMemberId(Long id, Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    Page<Reservation> findAllByMemberId(Long memberId, Pageable pageable);

    List<Reservation> findAllByMemberIdAndScheduleIdAndStatusOrderByCreatedAtDesc(
            Long memberId, Long scheduleId, ReservationStatus status);

    boolean existsByScheduleId(Long scheduleId);

    @Query("select case when count(r) > 0 then true else false end from Reservation r where r.scheduleId in :scheduleIds")
    boolean existsByScheduleIdIn(@Param("scheduleIds") Collection<Long> scheduleIds);

    @Query("select (count(r) > 0) from Reservation r where r.scheduleId = :scheduleId "
            + "and (r.scheduleSeatId = :scheduleSeatId or :scheduleSeatId member of r.seatIds) "
            + "and r.status in :statuses")
    boolean existsByScheduleIdAndScheduleSeatIdAndStatusIn(
            @Param("scheduleId") Long scheduleId,
            @Param("scheduleSeatId") Long scheduleSeatId,
            @Param("statuses") Collection<ReservationStatus> statuses
    );

    boolean existsByScheduleIdAndScheduleSeatIdAndStatus(
            Long scheduleId,
            Long scheduleSeatId,
            ReservationStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Reservation> findFirstByScheduleIdAndScheduleSeatIdAndStatusOrderByHoldExpiredAtDesc(
            Long scheduleId,
            Long scheduleSeatId,
            ReservationStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from Reservation r
            where r.status = :status
            and r.holdExpiredAt < :now
            order by r.holdExpiredAt asc
            """)
    List<Reservation> findExpiredHoldsForUpdate(
            @Param("status") ReservationStatus status,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );
}
