package com.seatflow.seatflow.domain.seat;

import com.seatflow.seatflow.global.config.jpa.BaseEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Seat extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String seatNumber;

    @Enumerated(EnumType.STRING)
    private SeatStatus status;

    @Builder
    private Seat(String seatNumber, SeatStatus status) {
        this.seatNumber = seatNumber;
        this.status = status;
    }

    public static Seat create(String seatNumber) {
        return Seat.builder()
                .seatNumber(seatNumber)
                .status(SeatStatus.AVAILABLE)
                .build();
    }

    public void hold() {
        this.status = SeatStatus.HOLD;
    }

    public void reserve() {
        this.status = SeatStatus.RESERVED;
    }

    public void available() {
        this.status = SeatStatus.AVAILABLE;
    }

}
