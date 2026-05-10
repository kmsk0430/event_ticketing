package com.eventticketing.dto.seat;

import com.eventticketing.domain.seat.Seat;
import com.eventticketing.domain.seat.SeatStatus;

public record SeatResponse(Long id, String seatNumber, SeatStatus status) {

    public static SeatResponse from(Seat seat) {
        return new SeatResponse(seat.getId(), seat.getSeatNumber(), seat.getStatus());
    }
}
