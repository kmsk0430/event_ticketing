package com.eventticketing.domain.event;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Event extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private Long venueId;

    @Builder
    private Event(String title, Long venueId) {
        this.title = title;
        this.venueId = venueId;
    }

    public static Event create(String title, Long venueId) {
        return Event.builder()
                .title(title)
                .venueId(venueId)
                .build();
    }
}
