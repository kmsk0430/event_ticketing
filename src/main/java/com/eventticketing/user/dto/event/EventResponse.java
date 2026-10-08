package com.eventticketing.user.dto.event;

import java.time.LocalDateTime;
import com.eventticketing.core.event.Event;

public record EventResponse(
        Long id,
        Long venueId,
        String title,
        // 판매 중(아직 시작 전)인 활성 회차 중 가장 이른 시작 시각. 없으면 null이며 화면은 "판매 마감"으로 표시한다.
        LocalDateTime nextStartsAt
) {

    public EventResponse(Long id, String title) {
        this(id, null, title, null);
    }

    public EventResponse(Long id, Long venueId, String title) {
        this(id, venueId, title, null);
    }

    public static EventResponse from(Event event) {
        return from(event, null);
    }

    public static EventResponse from(Event event, LocalDateTime nextStartsAt) {
        return new EventResponse(
                event.getId(),
                event.getVenueId(),
                event.getTitle(),
                nextStartsAt
        );
    }
}
