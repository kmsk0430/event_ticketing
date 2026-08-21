package com.eventticketing.admin.service;

import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class ScheduleSeatAdminService {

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
}
