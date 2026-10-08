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
import com.eventticketing.admin.dto.venue.VenueSeatBatchCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchDeleteRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchUpdateRequest;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
    /**
     * 좌석 목록 원자 생성. 요청 안 중복과 기존 좌석과의 중복을 Set 비교 한 번으로 찾고, 어느 좌석이 문제인지 index로 알려 준다.
     */
    public List<VenueSeatResponse> createSeatsBatch(Long venueId, VenueSeatBatchCreateRequest request) {
        Venue venue = getVenue(venueId);
        if (!venue.isActive()) {
            throw new BusinessException(ErrorCode.VENUE_INACTIVE, "Inactive venue cannot have new seats.");
        }
        Set<String> existing = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .map(seat -> seatKey(seat.getSection(), seat.getRowName(), seat.getSeatNumber()))
                .collect(Collectors.toSet());
        Set<String> inRequest = new HashSet<>();
        List<VenueSeat> seats = new ArrayList<>();
        for (int index = 0; index < request.seats().size(); index++) {
            VenueSeatCreateRequest item = request.seats().get(index);
            if (item.x() < 0 || item.y() < 0) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST,
                        "seats[" + index + "] has a negative coordinate.");
            }
            String key = seatKey(item.section(), item.rowName(), item.seatNumber());
            if (!inRequest.add(key)) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_ALREADY_EXISTS,
                        "seats[" + index + "] " + key + " is duplicated in the request.");
            }
            if (existing.contains(key)) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_ALREADY_EXISTS,
                        "seats[" + index + "] " + key + " already exists in the venue.");
            }
            seats.add(VenueSeat.create(venueId, item.section(), item.rowName(), item.seatNumber(),
                    item.x(), item.y(), item.seatType()));
        }
        return venueSeatRepository.saveAll(seats).stream().map(VenueSeatResponse::from).toList();
    }

    /**
     * 좌석 목록 원자 수정. 수정 후의 전체 (구역·열·번호)가 공연장 안에서 유일한지 메모리에서 확인한 뒤 적용한다.
     */
    public List<VenueSeatResponse> updateSeatsBatch(Long venueId, VenueSeatBatchUpdateRequest request) {
        validateVenueExists(venueId);
        Map<Long, VenueSeat> seatsById = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId)
                .stream().collect(Collectors.toMap(VenueSeat::getId, seat -> seat));
        Map<Long, VenueSeatBatchUpdateRequest.Item> itemsById = new LinkedHashMap<>();
        for (int index = 0; index < request.seats().size(); index++) {
            VenueSeatBatchUpdateRequest.Item item = request.seats().get(index);
            if (!seatsById.containsKey(item.seatId())) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND,
                        "seats[" + index + "] seatId " + item.seatId() + " does not belong to venue " + venueId + ".");
            }
            if (item.x() < 0 || item.y() < 0) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST,
                        "seats[" + index + "] has a negative coordinate.");
            }
            if (itemsById.put(item.seatId(), item) != null) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST,
                        "seats[" + index + "] seatId " + item.seatId() + " appears more than once.");
            }
        }
        Map<String, Long> keyOwners = new HashMap<>();
        for (VenueSeat seat : seatsById.values()) {
            VenueSeatBatchUpdateRequest.Item item = itemsById.get(seat.getId());
            String key = item == null
                    ? seatKey(seat.getSection(), seat.getRowName(), seat.getSeatNumber())
                    : seatKey(item.section(), item.rowName(), item.seatNumber());
            Long other = keyOwners.putIfAbsent(key, seat.getId());
            if (other != null) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_ALREADY_EXISTS,
                        key + " would be shared by seats " + other + " and " + seat.getId() + ".");
            }
        }
        List<VenueSeatResponse> updated = new ArrayList<>();
        for (VenueSeatBatchUpdateRequest.Item item : itemsById.values()) {
            VenueSeat seat = seatsById.get(item.seatId());
            seat.update(item.section(), item.rowName(), item.seatNumber(), item.x(), item.y(), item.seatType());
            if (Boolean.FALSE.equals(item.active())) {
                seat.deactivate();
            }
            updated.add(VenueSeatResponse.from(seat));
        }
        return updated;
    }

    /**
     * 좌석 일괄 삭제. 다른 공연장의 좌석 id가 섞여 있으면 전부 거절한다.
     * 회차 좌석(schedule_seat)은 복사본이라 참조를 끊지 않는다. 다음 회차 생성부터 복사 대상에서 빠진다.
     */
    public int deleteSeatsBatch(Long venueId, VenueSeatBatchDeleteRequest request) {
        validateVenueExists(venueId);
        List<VenueSeat> seats = venueSeatRepository.findAllById(request.seatIds());
        Set<Long> found = seats.stream().map(VenueSeat::getId).collect(Collectors.toSet());
        for (int index = 0; index < request.seatIds().size(); index++) {
            Long seatId = request.seatIds().get(index);
            if (!found.contains(seatId)) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND,
                        "seatIds[" + index + "] " + seatId + " does not exist.");
            }
        }
        for (VenueSeat seat : seats) {
            if (!seat.getVenueId().equals(venueId)) {
                throw new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND,
                        "seat " + seat.getId() + " does not belong to venue " + venueId + ".");
            }
        }
        // deleteAllInBatch는 JPQL 벌크 삭제라 영속성 컨텍스트에 엔티티가 남는다. 좌석 수가 작아 엔티티 단위 삭제로 둔다.
        venueSeatRepository.deleteAll(seats);
        return seats.size();
    }

    private static String seatKey(String section, String rowName, String seatNumber) {
        return section + "/" + rowName + "/" + seatNumber;
    }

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
