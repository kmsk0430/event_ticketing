package com.eventticketing.admin.dto.event;

import com.eventticketing.core.event.EventSchedule;

import java.time.LocalDateTime;

public record EventScheduleResponse(
        Long id,
        Long eventId,
        LocalDateTime startsAt,
        LocalDateTime endsAt,
        boolean active
) {

    public EventScheduleResponse(Long id, Long eventId, LocalDateTime startsAt, LocalDateTime endsAt) {
        this(id, eventId, startsAt, endsAt, true);
    }

    public static EventScheduleResponse from(EventSchedule eventSchedule) {
        return new EventScheduleResponse(
                eventSchedule.getId(),
                eventSchedule.getEventId(),
                eventSchedule.getStartsAt(),
                eventSchedule.getEndsAt(),
                eventSchedule.isActive()
        );
    }
}
