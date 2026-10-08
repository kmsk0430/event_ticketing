package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.admin.dto.scheduleseat.SectionPriceUpdateResponse;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class ScheduleSeatAdminService {

    private final ScheduleSeatRepository scheduleSeatRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final VenueSeatRepository venueSeatRepository;

    @Transactional(readOnly = true)
    public java.util.List<ScheduleSeatResponse> getSeats(Long scheduleId) {
        if (!eventScheduleRepository.existsById(scheduleId)) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND, "Event schedule not found.");
        }
        return scheduleSeatRepository.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(scheduleId)
                .stream().map(ScheduleSeatResponse::from).toList();
    }

    public ScheduleSeatResponse create(ScheduleSeatCreateRequest request) {
        if (!eventScheduleRepository.existsById(request.scheduleId())) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND, "Event schedule not found.");
        }
        VenueSeat venueSeat = venueSeatRepository.findById(request.venueSeatId())
                .orElseThrow(() -> new BusinessException(ErrorCode.VENUE_SEAT_NOT_FOUND, "Venue seat not found."));
        if (scheduleSeatRepository.existsByScheduleIdAndVenueSeatId(request.scheduleId(), request.venueSeatId())) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_ALREADY_EXISTS, "Venue seat already exists in event schedule.");
        }

        ScheduleSeat scheduleSeat = ScheduleSeat.createFromVenueSeat(request.scheduleId(), venueSeat, request.price());

        ScheduleSeat savedSeat = scheduleSeatRepository.save(scheduleSeat);

        return ScheduleSeatResponse.from(savedSeat);
    }

    /**
     * 구역 좌석의 가격을 일괄 변경한다. 선점·예약 진행 중인 좌석의 가격을 바꾸면 결제 금액
     * 스냅샷과 어긋나므로 AVAILABLE 좌석만 바꾸고, 건너뛴 수를 함께 반환한다.
     */
    public SectionPriceUpdateResponse updateSectionPrice(Long scheduleId, String section, Long price) {
        if (!eventScheduleRepository.existsById(scheduleId)) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND, "Event schedule not found.");
        }
        long sectionSeats = scheduleSeatRepository.countByScheduleIdAndSection(scheduleId, section);
        if (sectionSeats == 0) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_SECTION_NOT_FOUND, "Schedule seat section not found.");
        }

        int updated = scheduleSeatRepository.updateSectionPriceIfAvailable(
                scheduleId, section, price, ScheduleSeatStatus.AVAILABLE);

        return new SectionPriceUpdateResponse(scheduleId, section, price, updated, sectionSeats - updated);
    }

    /**
     * 좌석 한 개의 가격을 변경한다. AVAILABLE이 아닌 좌석은 거절한다.
     */
    public ScheduleSeatResponse updateSeatPrice(Long scheduleSeatId, Long price) {
        if (!scheduleSeatRepository.existsById(scheduleSeatId)) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND, "Schedule seat not found.");
        }

        int updated = scheduleSeatRepository.updatePriceIfAvailable(
                scheduleSeatId, price, ScheduleSeatStatus.AVAILABLE);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_PRICE_LOCKED, "Only available schedule seat price can be changed.");
        }

        ScheduleSeat scheduleSeat = scheduleSeatRepository.findById(scheduleSeatId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND, "Schedule seat not found."));

        return ScheduleSeatResponse.from(scheduleSeat);
    }
}
