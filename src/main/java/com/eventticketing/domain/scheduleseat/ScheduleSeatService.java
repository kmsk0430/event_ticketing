package com.eventticketing.domain.scheduleseat;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.venue.VenueSeat;
import com.eventticketing.domain.venue.VenueSeatRepository;
import com.eventticketing.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.dto.scheduleseat.ScheduleSeatResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class ScheduleSeatService {

    private final ScheduleSeatRepository scheduleSeatRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final VenueSeatRepository venueSeatRepository;

    public ScheduleSeatResponse create(ScheduleSeatCreateRequest request) {
        if (!eventScheduleRepository.existsById(request.scheduleId())) {
            throw new IllegalArgumentException("Event schedule not found.");
        }
        VenueSeat venueSeat = venueSeatRepository.findById(request.venueSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Venue seat not found."));
        if (scheduleSeatRepository.existsByScheduleIdAndVenueSeatId(request.scheduleId(), request.venueSeatId())) {
            throw new IllegalArgumentException("Venue seat already exists in event schedule.");
        }

        ScheduleSeat scheduleSeat = ScheduleSeat.createFromVenueSeat(request.scheduleId(), venueSeat, request.price());

        ScheduleSeat savedSeat = scheduleSeatRepository.save(scheduleSeat);

        return ScheduleSeatResponse.from(savedSeat);
    }

    public List<ScheduleSeatResponse> getSeats(Long scheduleId) {
        if (!eventScheduleRepository.existsById(scheduleId)) {
            throw new IllegalArgumentException("Event schedule not found.");
        }

        return scheduleSeatRepository.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(scheduleId).stream()
                .map(ScheduleSeatResponse::from)
                .toList();
    }
}
