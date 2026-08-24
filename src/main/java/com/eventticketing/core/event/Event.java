package com.eventticketing.core.event;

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

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active;

    @Builder
    private Event(String title, Long venueId, boolean active) {
        this.title = title;
        this.venueId = venueId;
        this.active = active;
    }

    public static Event create(String title, Long venueId) {
        return Event.builder()
                .title(title)
                .venueId(venueId)
                .active(true)
                .build();
    }

    public void update(String title, Long venueId) {
        this.title = title;
        this.venueId = venueId;
    }

    public void deactivate() {
        this.active = false;
    }
}
