package com.eventticketing.domain.venue;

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

    @Builder
    private Venue(String name, String address) {
        this.name = name;
        this.address = address;
    }

    public static Venue create(String name, String address) {
        return Venue.builder()
                .name(name)
                .address(address)
                .build();
    }
}
