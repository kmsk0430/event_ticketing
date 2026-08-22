package com.eventticketing.core.scheduleseat;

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

    long countByScheduleIdAndSection(Long scheduleId, String section);

    /**
     * 가격 변경은 AVAILABLE 좌석만 허용한다. 선점·예약된 좌석의 가격을 바꾸면 진행 중 결제의
     * 금액 스냅샷과 어긋나므로, 상태 조건을 UPDATE에 넣어 선점과의 레이스 없이 원자적으로 거른다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScheduleSeat s
            set s.price = :price
            where s.scheduleId = :scheduleId
            and s.section = :section
            and s.status = :availableStatus
            """)
    int updateSectionPriceIfAvailable(
            @Param("scheduleId") Long scheduleId,
            @Param("section") String section,
            @Param("price") Long price,
            @Param("availableStatus") ScheduleSeatStatus availableStatus
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScheduleSeat s
            set s.price = :price
            where s.id = :id
            and s.status = :availableStatus
            """)
    int updatePriceIfAvailable(
            @Param("id") Long id,
            @Param("price") Long price,
            @Param("availableStatus") ScheduleSeatStatus availableStatus
    );
}
