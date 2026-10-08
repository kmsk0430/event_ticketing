package com.eventticketing.user.service;

import java.util.stream.Collectors;
import java.util.Map;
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
        Page<Event> events = eventRepository
                .findByActiveTrueAndTitleContainingIgnoreCase(title == null ? "" : title, pageable);
        Map<Long, LocalDateTime> nextStarts = nextStartsAt(events.getContent().stream().map(Event::getId).toList());

        return PageResponse.from(events.map(event -> EventResponse.from(event, nextStarts.get(event.getId()))));
    }

    public EventResponse getEvent(Long eventId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_NOT_FOUND));
        if (!event.isActive()) {
            throw new BusinessException(ErrorCode.EVENT_NOT_FOUND);
        }

        return EventResponse.from(event, nextStartsAt(List.of(eventId)).get(eventId));
    }

    // 판매 중 회차가 없는(끝났거나 진행 중만 남은) 이벤트는 nextStartsAt이 null이다. 목록 한 페이지당 쿼리 한 번.
    private Map<Long, LocalDateTime> nextStartsAt(List<Long> eventIds) {
        if (eventIds.isEmpty()) return Map.of();
        return eventScheduleRepository.findNextStartsAtByEventIds(eventIds, LocalDateTime.now()).stream()
                .collect(Collectors.toMap(
                        EventScheduleRepository.EventNextStart::getEventId,
                        EventScheduleRepository.EventNextStart::getNextStartsAt));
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
