package com.seatflow.seatflow.domain.seat;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SeatRepository extends JpaRepository<Seat, Long> {

    boolean existsBySeatNumber(String seatNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Seat s where s.id = :id")
    Optional<Seat> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = :holdStatus
            where s.id = :id
            and s.status = :availableStatus
            """)
    int holdIfAvailable(
            @Param("id") Long id,
            @Param("availableStatus") SeatStatus availableStatus,
            @Param("holdStatus") SeatStatus holdStatus
    );
}
