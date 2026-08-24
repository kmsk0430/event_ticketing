package com.eventticketing.core.venue;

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
public class Venue extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    private String address;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active;

    @Builder
    private Venue(String name, String address, boolean active) {
        this.name = name;
        this.address = address;
        this.active = active;
    }

    public static Venue create(String name, String address) {
        return Venue.builder()
                .name(name)
                .address(address)
                .active(true)
                .build();
    }

    public void update(String name, String address) {
        this.name = name;
        this.address = address;
    }

    public void deactivate() {
        this.active = false;
    }
}
