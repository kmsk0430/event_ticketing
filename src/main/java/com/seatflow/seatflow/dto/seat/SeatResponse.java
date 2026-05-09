package com.seatflow.seatflow.dto.seat;

import com.seatflow.seatflow.domain.seat.Seat;
import com.seatflow.seatflow.domain.seat.SeatStatus;

public record SeatResponse(Long id, String seatNumber, SeatStatus status) {

    public static SeatResponse from(Seat seat) {
        return new SeatResponse(seat.getId(), seat.getSeatNumber(), seat.getStatus());
    }
}
