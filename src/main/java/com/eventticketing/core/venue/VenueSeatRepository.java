package com.eventticketing.core.venue;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VenueSeatRepository extends JpaRepository<VenueSeat, Long> {

    boolean existsByVenueIdAndSectionAndRowNameAndSeatNumber(
            Long venueId,
            String section,
            String rowName,
            String seatNumber
    );

    List<VenueSeat> findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(Long venueId);

    boolean existsByVenueIdAndSectionAndRowNameAndSeatNumberAndIdNot(
            Long venueId, String section, String rowName, String seatNumber, Long id
    );
}
