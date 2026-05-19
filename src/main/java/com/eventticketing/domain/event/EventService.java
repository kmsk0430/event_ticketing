package com.eventticketing.domain.event;

import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.venue.VenueRepository;
import com.eventticketing.domain.venue.VenueSeatRepository;
import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class EventService {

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
        createScheduleSeats(savedEventSchedule.getId(), event.getVenueId());

        return EventScheduleResponse.from(savedEventSchedule);
    }

    private void createScheduleSeats(Long scheduleId, Long venueId) {
        var seats = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .filter(venueSeat -> venueSeat.isActive())
                .map(venueSeat -> ScheduleSeat.createFromVenueSeat(scheduleId, venueSeat))
                .toList();

        scheduleSeatRepository.saveAll(seats);
    }
}
