package com.eventticketing.dto.event;

import com.eventticketing.domain.event.Event;

public record EventResponse(
        Long id,
        Long venueId,
        String title
) {

    public EventResponse(Long id, String title) {
        this(id, null, title);
    }

    public static EventResponse from(Event event) {
        return new EventResponse(
                event.getId(),
                event.getVenueId(),
                event.getTitle()
        );
    }
}
