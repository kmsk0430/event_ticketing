package com.eventticketing.domain.scheduleseat;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public interface ScheduleSeatRepository extends JpaRepository<ScheduleSeat, Long> {

    boolean existsByScheduleIdAndSeatNumber(Long scheduleId, String seatNumber);

    boolean existsByScheduleIdAndVenueSeatId(Long scheduleId, Long venueSeatId);

    boolean existsByIdAndScheduleId(Long id, Long scheduleId);

    List<ScheduleSeat> findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(Long scheduleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ScheduleSeat s where s.id = :id")
    Optional<ScheduleSeat> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScheduleSeat s
            set s.status = :holdStatus
            where s.id = :id
            and s.scheduleId = :scheduleId
            and s.status = :availableStatus
            """)
    int holdIfAvailable(
            @Param("id") Long id,
            @Param("scheduleId") Long scheduleId,
            @Param("availableStatus") ScheduleSeatStatus availableStatus,
            @Param("holdStatus") ScheduleSeatStatus holdStatus
    );
}
