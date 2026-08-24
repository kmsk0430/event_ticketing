package com.eventticketing.core.scheduleseat;

import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatType;
import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(uniqueConstraints = {
        @UniqueConstraint(name = "uk_seat_schedule_venue_seat", columnNames = {"schedule_id", "venue_seat_id"})
})
public class ScheduleSeat extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long scheduleId;

    @Column(nullable = false)
    private Long venueSeatId;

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
    private Long price;

    @Convert(converter = EnumConverters.ScheduleSeatStatusConverter.class)
    @Column(length = 20)
    private ScheduleSeatStatus status;

    @Builder
    private ScheduleSeat(
            Long scheduleId,
            Long venueSeatId,
            String section,
            String rowName,
            String seatNumber,
            Integer x,
            Integer y,
            VenueSeatType seatType,
            Long price,
            ScheduleSeatStatus status
    ) {
        this.scheduleId = scheduleId;
        this.venueSeatId = venueSeatId;
        this.section = section;
        this.rowName = rowName;
        this.seatNumber = seatNumber;
        this.x = x;
        this.y = y;
        this.seatType = seatType;
        this.price = price;
        this.status = status;
    }

    public static ScheduleSeat createFromVenueSeat(Long scheduleId, VenueSeat venueSeat, Long price) {
        return ScheduleSeat.builder()
                .scheduleId(scheduleId)
                .venueSeatId(venueSeat.getId())
                .section(venueSeat.getSection())
                .rowName(venueSeat.getRowName())
                .seatNumber(venueSeat.getSeatNumber())
                .x(venueSeat.getX())
                .y(venueSeat.getY())
                .seatType(venueSeat.getSeatType())
                .price(price)
                .status(ScheduleSeatStatus.AVAILABLE)
                .build();
    }

    public static ScheduleSeat create(Long scheduleId, String seatNumber, Long price) {
        return ScheduleSeat.builder()
                .scheduleId(scheduleId)
                .venueSeatId(Math.abs((long) seatNumber.hashCode()))
                .section("DEFAULT")
                .rowName("DEFAULT")
                .seatNumber(seatNumber)
                .x(0)
                .y(0)
                .seatType(VenueSeatType.NORMAL)
                .price(price)
                .status(ScheduleSeatStatus.AVAILABLE)
                .build();
    }

    public void hold() {
        this.status = ScheduleSeatStatus.HOLD;
    }

    public void reserve() {
        this.status = ScheduleSeatStatus.RESERVED;
    }

    public void available() {
        this.status = ScheduleSeatStatus.AVAILABLE;
    }

}
