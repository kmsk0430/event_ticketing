package com.eventticketing.core.venue;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_venue_seat_position",
                        columnNames = {"venue_id", "section", "row_name", "seat_number"}
                )
        },
        indexes = {
                @Index(name = "idx_venue_seat_venue", columnList = "venue_id")
        }
)
public class VenueSeat extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long venueId;

    @Column(nullable = false)
    private String section;

    @Column(nullable = false)
    private String rowName;

    @Column(nullable = false)
    private String seatNumber;

    @Column(nullable = false)
    private Integer x;

    @Column(nullable = false)
    private Integer y;

    @Convert(converter = EnumConverters.VenueSeatTypeConverter.class)
    @Column(nullable = false, length = 20)
    private VenueSeatType seatType;

    @Column(nullable = false)
    private boolean active;

    @Builder
    private VenueSeat(
            Long venueId,
            String section,
            String rowName,
            String seatNumber,
            Integer x,
            Integer y,
            VenueSeatType seatType,
            boolean active
    ) {
        this.venueId = venueId;
        this.section = section;
        this.rowName = rowName;
        this.seatNumber = seatNumber;
        this.x = x;
        this.y = y;
        this.seatType = seatType;
        this.active = active;
    }

    public static VenueSeat create(
            Long venueId,
            String section,
            String rowName,
            String seatNumber,
            Integer x,
            Integer y,
            VenueSeatType seatType
    ) {
        return VenueSeat.builder()
                .venueId(venueId)
                .section(section)
                .rowName(rowName)
                .seatNumber(seatNumber)
                .x(x)
                .y(y)
                .seatType(seatType)
                .active(true)
                .build();
    }

    public void update(String section, String rowName, String seatNumber, Integer x, Integer y, VenueSeatType seatType) {
        this.section = section;
        this.rowName = rowName;
        this.seatNumber = seatNumber;
        this.x = x;
        this.y = y;
        this.seatType = seatType;
    }

    public void deactivate() {
        this.active = false;
    }
}
