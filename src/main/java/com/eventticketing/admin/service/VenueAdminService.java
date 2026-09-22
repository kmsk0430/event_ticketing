package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueSeat;

import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeatRepository;

import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
import com.eventticketing.admin.dto.venue.VenueSeatUpdateRequest;
import com.eventticketing.admin.dto.venue.VenueUpdateRequest;
import com.eventticketing.core.event.EventRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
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
    private final EventRepository eventRepository;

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

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<VenueResponse> getVenues() {
        return venueRepository.findAllByOrderByNameAsc().stream().map(VenueResponse::from).toList();
    }

    public VenueResponse update(Long venueId, VenueUpdateRequest request) {
        Venue venue = getVenue(venueId);
        venue.update(request.name(), request.address());
        return VenueResponse.from(venue);
    }

    public VenueResponse deactivate(Long venueId) {
        Venue venue = getVenue(venueId);
        if (eventRepository.existsByVenueIdAndActiveTrue(venueId)) {
            throw new BusinessException(ErrorCode.VENUE_HAS_ACTIVE_EVENTS, "Venue with active events cannot be deactivated.");
        }
        venue.deactivate();
        return VenueResponse.from(venue);
    }

    public List<VenueSeatResponse> createSeats(Long venueId, VenueSeatBulkCreateRequest request) {
        validateVenueExists(venueId);
        if (request.startNumber() > request.endNumber()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "startNumber must be less than or equal to endNumber.");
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

    @Transactional(propagation = Propagation.SUPPORTS)
    public List<VenueSeatResponse> getSeats(Long venueId) {
        validateVenueExists(venueId);

        return venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .map(VenueSeatResponse::from)
                .toList();
    }

    public VenueSeatResponse updateSeat(Long venueId, Long seatId, VenueSeatUpdateRequest request) {
        validateVenueExists(venueId);
        VenueSeat seat = getVenueSeat(venueId, seatId);
        if (venueSeatRepository.existsByVenueIdAndSectionAndRowNameAndSeatNumberAndIdNot(
                venueId, request.section(), request.rowName(), request.seatNumber(), seatId
        )) {
            throw new BusinessException(ErrorCode.VENUE_SEAT_ALREADY_EXISTS, "Venue seat already exists.");
        }
        seat.update(request.section(), request.rowName(), request.seatNumber(), request.x(), request.y(), request.seatType());
        return VenueSeatResponse.from(seat);
    }

    public VenueSeatResponse deactivateSeat(Long venueId, Long seatId) {
        validateVenueExists(venueId);
        VenueSeat seat = getVenueSeat(venueId, seatId);
        seat.deactivate();
        return VenueSeatResponse.from(seat);
    }

    private void validateVenueExists(Long venueId) {
        if (!venueRepository.existsById(venueId)) {
            throw new BusinessException(ErrorCode.VENUE_NOT_FOUND, "Venue not found.");
        }
    }

    private Venue getVenue(Long venueId) {
        return venueRepository.findById(venueId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VENUE_NOT_FOUND, "Venue not found."));
    }

    private VenueSeat getVenueSeat(Long venueId, Long seatId) {
        VenueSeat seat = venueSeatRepository.findById(seatId)
                .orElseThrow(() -> new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND, "Venue seat not found."));
        if (!seat.getVenueId().equals(venueId)) {
            throw new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND, "Venue seat not found.");
        }
        return seat;
    }

    private void validateSeatNotExists(Long venueId, String section, String rowName, String seatNumber) {
        if (venueSeatRepository.existsByVenueIdAndSectionAndRowNameAndSeatNumber(
                venueId,
                section,
                rowName,
                seatNumber
        )) {
            throw new BusinessException(ErrorCode.VENUE_SEAT_ALREADY_EXISTS, "Venue seat already exists.");
        }
    }
}
