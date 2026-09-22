package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.global.response.PageResponse;
import com.eventticketing.user.dto.event.EventResponse;
import com.eventticketing.user.dto.event.EventScheduleResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EventQueryService {

    private final EventRepository eventRepository;
    private final EventScheduleRepository eventScheduleRepository;

    public PageResponse<EventResponse> getEvents(String title, Pageable pageable) {
        Page<EventResponse> events = eventRepository
                .findByActiveTrueAndTitleContainingIgnoreCase(title == null ? "" : title, pageable)
                .map(EventResponse::from);

        return PageResponse.from(events);
    }

    public EventResponse getEvent(Long eventId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND));
        if (!event.isActive()) {
            throw new BusinessException(ErrorCode.EVENT_NOT_FOUND);
        }

        return EventResponse.from(event);
    }

    public List<EventScheduleResponse> getSchedules(Long eventId, boolean includeEnded) {
        getActiveEvent(eventId);

        List<EventSchedule> schedules = includeEnded
                ? eventScheduleRepository.findAllByEventIdAndActiveTrueOrderByStartsAtAsc(eventId)
                : eventScheduleRepository.findAllByEventIdAndActiveTrueAndEndsAtAfterOrderByStartsAtAsc(eventId, LocalDateTime.now());

        return schedules.stream()
                .map(EventScheduleResponse::from)
                .toList();
    }

    public EventScheduleResponse getSchedule(Long scheduleId) {
        EventSchedule schedule = eventScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND));
        getActiveEvent(schedule.getEventId());
        if (!schedule.isActive()) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
        }

        return EventScheduleResponse.from(schedule);
    }

    private Event getActiveEvent(Long eventId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND));
        if (!event.isActive()) {
            throw new BusinessException(ErrorCode.EVENT_NOT_FOUND);
        }
        return event;
    }
}
