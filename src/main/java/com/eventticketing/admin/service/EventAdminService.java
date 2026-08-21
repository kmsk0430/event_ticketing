package com.eventticketing.admin.service;

import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeatRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class EventAdminService {

    private final EventRepository eventRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final VenueRepository venueRepository;
    private final VenueSeatRepository venueSeatRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;

    public EventResponse create(EventCreateRequest request) {
        if (!venueRepository.existsById(request.venueId())) {
            throw new IllegalArgumentException("Venue not found.");
        }

        Event event = Event.create(request.title(), request.venueId());
        Event savedEvent = eventRepository.save(event);

        return EventResponse.from(savedEvent);
    }

    public EventScheduleResponse createSchedule(EventScheduleCreateRequest request) {
        Event event = eventRepository.findById(request.eventId())
                .orElseThrow(() -> new IllegalArgumentException("Event not found."));

        EventSchedule eventSchedule = EventSchedule.create(request.eventId(), request.startsAt(), request.endsAt());
        EventSchedule savedEventSchedule = eventScheduleRepository.save(eventSchedule);
        createScheduleSeats(savedEventSchedule.getId(), event.getVenueId(), request.defaultPrice());

        return EventScheduleResponse.from(savedEventSchedule);
    }

    private void createScheduleSeats(Long scheduleId, Long venueId, Long defaultPrice) {
        var seats = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .filter(venueSeat -> venueSeat.isActive())
                .map(venueSeat -> ScheduleSeat.createFromVenueSeat(scheduleId, venueSeat, defaultPrice))
                .toList();

        scheduleSeatRepository.saveAll(seats);
    }
}
