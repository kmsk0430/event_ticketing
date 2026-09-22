package com.eventticketing.admin.service;

import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.global.exception.BusinessException;

import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.admin.dto.event.EventScheduleUpdateRequest;
import com.eventticketing.admin.dto.event.EventUpdateRequest;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeatRepository;
import com.eventticketing.core.reservation.ReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class EventAdminService {

    private final EventRepository eventRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final VenueRepository venueRepository;
    private final VenueSeatRepository venueSeatRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final ReservationRepository reservationRepository;

    public EventResponse create(EventCreateRequest request) {
        var venue = venueRepository.findById(request.venueId())
                .orElseThrow(() -> new BusinessException(ErrorCode.VENUE_NOT_FOUND, "Venue not found."));
        if (!venue.isActive()) {
            throw new BusinessException(ErrorCode.VENUE_INACTIVE, "Inactive venue cannot be used.");
        }

        Event event = Event.create(request.title(), request.venueId());
        Event savedEvent = eventRepository.save(event);

        return EventResponse.from(savedEvent);
    }

    public EventScheduleResponse createSchedule(EventScheduleCreateRequest request) {
        Event event = eventRepository.findById(request.eventId())
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND, "Event not found."));
        if (!event.isActive()) {
            throw new BusinessException(ErrorCode.EVENT_INACTIVE, "Inactive event cannot have a new schedule.");
        }

        EventSchedule eventSchedule = EventSchedule.create(request.eventId(), request.startsAt(), request.endsAt());
        EventSchedule savedEventSchedule = eventScheduleRepository.save(eventSchedule);
        createScheduleSeats(savedEventSchedule.getId(), event.getVenueId(), request.defaultPrice());

        return EventScheduleResponse.from(savedEventSchedule);
    }

    @Transactional(readOnly = true)
    public List<EventResponse> getEvents() {
        return eventRepository.findAll().stream().map(EventResponse::from).toList();
    }

    public EventResponse update(Long eventId, EventUpdateRequest request) {
        Event event = getEvent(eventId);
        if (!venueRepository.existsById(request.venueId())) {
            throw new BusinessException(ErrorCode.VENUE_NOT_FOUND, "Venue not found.");
        }
        if (!event.getVenueId().equals(request.venueId()) && eventScheduleRepository.existsByEventId(eventId)) {
            throw new BusinessException(ErrorCode.EVENT_VENUE_LOCKED, "Event venue cannot be changed after a schedule is created.");
        }
        event.update(request.title(), request.venueId());
        return EventResponse.from(event);
    }

    public EventResponse deactivate(Long eventId) {
        Event event = getEvent(eventId);
        List<Long> scheduleIds = eventScheduleRepository.findAllByEventIdOrderByStartsAtAsc(eventId).stream()
                .map(EventSchedule::getId)
                .toList();
        if (!scheduleIds.isEmpty() && reservationRepository.existsByScheduleIdIn(scheduleIds)) {
            throw new BusinessException(ErrorCode.EVENT_HAS_RESERVATIONS, "Event with reservation history cannot be deactivated.");
        }
        event.deactivate();
        return EventResponse.from(event);
    }

    @Transactional(readOnly = true)
    public List<EventScheduleResponse> getSchedules(Long eventId) {
        getEvent(eventId);
        return eventScheduleRepository.findAllByEventIdOrderByStartsAtAsc(eventId).stream()
                .map(EventScheduleResponse::from)
                .toList();
    }

    public EventScheduleResponse updateSchedule(Long scheduleId, EventScheduleUpdateRequest request) {
        EventSchedule schedule = getSchedule(scheduleId);
        validateScheduleHasNoReservations(scheduleId);
        schedule.update(request.startsAt(), request.endsAt());
        return EventScheduleResponse.from(schedule);
    }

    public EventScheduleResponse deactivateSchedule(Long scheduleId) {
        EventSchedule schedule = getSchedule(scheduleId);
        validateScheduleHasNoReservations(scheduleId);
        schedule.deactivate();
        return EventScheduleResponse.from(schedule);
    }

    private Event getEvent(Long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND, "Event not found."));
    }

    private EventSchedule getSchedule(Long scheduleId) {
        return eventScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND, "Event schedule not found."));
    }

    private void validateScheduleHasNoReservations(Long scheduleId) {
        if (reservationRepository.existsByScheduleId(scheduleId)) {
            throw new BusinessException(ErrorCode.EVENT_HAS_RESERVATIONS, "Event schedule with reservation history cannot be changed.");
        }
    }

    private void createScheduleSeats(Long scheduleId, Long venueId, Long defaultPrice) {
        var seats = venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venueId).stream()
                .filter(venueSeat -> venueSeat.isActive())
                .map(venueSeat -> ScheduleSeat.createFromVenueSeat(scheduleId, venueSeat, defaultPrice))
                .toList();

        scheduleSeatRepository.saveAll(seats);
    }
}
