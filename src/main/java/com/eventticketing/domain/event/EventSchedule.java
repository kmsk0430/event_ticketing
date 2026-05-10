package com.eventticketing.domain.event;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventSchedule extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long eventId;

    private LocalDateTime startsAt;

    private LocalDateTime endsAt;

    @Builder
    private EventSchedule(Long eventId, LocalDateTime startsAt, LocalDateTime endsAt) {
        this.eventId = eventId;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public static EventSchedule create(Long eventId, LocalDateTime startsAt, LocalDateTime endsAt) {
        if (!startsAt.isBefore(endsAt)) {
            throw new IllegalArgumentException("Event schedule startsAt must be before endsAt.");
        }

        return EventSchedule.builder()
                .eventId(eventId)
                .startsAt(startsAt)
                .endsAt(endsAt)
                .build();
    }
}
