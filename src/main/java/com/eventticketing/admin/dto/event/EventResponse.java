package com.eventticketing.admin.dto.event;

import com.eventticketing.core.event.Event;

public record EventResponse(
        Long id,
        Long venueId,
        String title,
        boolean active
) {
    public EventResponse(Long id, Long venueId, String title) {
        this(id, venueId, title, true);
    }

    public static EventResponse from(Event event) {
        return new EventResponse(
                event.getId(),
                event.getVenueId(),
                event.getTitle(),
                event.isActive()
        );
    }
}
