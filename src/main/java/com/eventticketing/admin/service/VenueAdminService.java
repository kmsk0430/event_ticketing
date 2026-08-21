package com.eventticketing.admin.service;

import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueSeat;

import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeatRepository;

import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class VenueAdminService {

    private final VenueRepository venueRepository;
    private final VenueSeatRepository venueSeatRepository;

    public VenueResponse create(VenueCreateRequest request) {
        Venue venue = Venue.create(request.name(), request.address());
        Venue savedVenue = venueRepository.save(venue);

        return VenueResponse.from(savedVenue);
    }

    public VenueSeatResponse createSeat(Long venueId, VenueSeatCreateRequest request) {
        validateVenueExists(venueId);
        validateSeatNotExists(venueId, request.section(), request.rowName(), request.seatNumber());

        VenueSeat venueSeat = VenueSeat.create(
                venueId,
                request.section(),
                request.rowName(),
                request.seatNumber(),
                request.x(),
                request.y(),
                request.seatType()
        );
        VenueSeat savedSeat = venueSeatRepository.save(venueSeat);

        return VenueSeatResponse.from(savedSeat);
    }

    public List<VenueSeatResponse> createSeats(Long venueId, VenueSeatBulkCreateRequest request) {
        validateVenueExists(venueId);
        if (request.startNumber() > request.endNumber()) {
            throw new IllegalArgumentException("startNumber must be less than or equal to endNumber.");
        }

        List<VenueSeat> venueSeats = new ArrayList<>();
        for (int number = request.startNumber(); number <= request.endNumber(); number++) {
            String seatNumber = String.valueOf(number);
            validateSeatNotExists(venueId, request.section(), request.rowName(), seatNumber);
            venueSeats.add(VenueSeat.create(
                    venueId,
                    request.section(),
                    request.rowName(),
                    seatNumber,
                    request.startX() + ((number - request.startNumber()) * request.gapX()),
                    request.startY(),
                    request.seatType()
            ));
        }

        return venueSeatRepository.saveAll(venueSeats).stream()
                .map(VenueSeatResponse::from)
                .toList();
    }

    @Transactional(Transactional.TxType.SUPPORTS)
    public List<VenueSeatResponse> getSeats(Long venueId) {
        validateVenueExists(venueId);

        return venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .map(VenueSeatResponse::from)
                .toList();
    }

    private void validateVenueExists(Long venueId) {
        if (!venueRepository.existsById(venueId)) {
            throw new IllegalArgumentException("Venue not found.");
        }
    }

    private void validateSeatNotExists(Long venueId, String section, String rowName, String seatNumber) {
        if (venueSeatRepository.existsByVenueIdAndSectionAndRowNameAndSeatNumber(
                venueId,
                section,
                rowName,
                seatNumber
        )) {
            throw new IllegalArgumentException("Venue seat already exists.");
        }
    }
}
