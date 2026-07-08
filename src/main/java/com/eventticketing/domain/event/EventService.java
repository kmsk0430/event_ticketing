package com.eventticketing.domain.event;

import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.venue.VenueRepository;
import com.eventticketing.domain.venue.VenueSeatRepository;
import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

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
        createScheduleSeats(savedEventSchedule.getId(), event.getVenueId(), request.defaultPrice());

        return EventScheduleResponse.from(savedEventSchedule);
    }

    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getEvents(String title, Pageable pageable) {
        Page<EventResponse> events = eventRepository
                .findByTitleContainingIgnoreCase(title == null ? "" : title, pageable)
                .map(EventResponse::from);

        return PageResponse.from(events);
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(Long eventId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found."));

        return EventResponse.from(event);
    }

    @Transactional(readOnly = true)
    public List<EventScheduleResponse> getSchedules(Long eventId, boolean includeEnded) {
        if (!eventRepository.existsById(eventId)) {
            throw new IllegalArgumentException("Event not found.");
        }

        List<EventSchedule> schedules = includeEnded
                ? eventScheduleRepository.findAllByEventIdOrderByStartsAtAsc(eventId)
                : eventScheduleRepository.findAllByEventIdAndEndsAtAfterOrderByStartsAtAsc(eventId, LocalDateTime.now());

        return schedules.stream()
                .map(EventScheduleResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public EventScheduleResponse getSchedule(Long scheduleId) {
        EventSchedule schedule = eventScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new IllegalArgumentException("Event schedule not found."));

        return EventScheduleResponse.from(schedule);
    }

    private void createScheduleSeats(Long scheduleId, Long venueId, Long defaultPrice) {
        var seats = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .filter(venueSeat -> venueSeat.isActive())
                .map(venueSeat -> ScheduleSeat.createFromVenueSeat(scheduleId, venueSeat, defaultPrice))
                .toList();

        scheduleSeatRepository.saveAll(seats);
    }
}
