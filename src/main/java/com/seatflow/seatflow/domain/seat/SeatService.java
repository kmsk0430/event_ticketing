package com.seatflow.seatflow.domain.seat;

import com.seatflow.seatflow.dto.seat.SeatCreateRequest;
import com.seatflow.seatflow.dto.seat.SeatResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Transactional
public class SeatService {

    private final SeatRepository seatRepository;

    public SeatResponse create(SeatCreateRequest request) {
        if (seatRepository.existsBySeatNumber(request.seatNumber())) {
            throw new IllegalArgumentException("Seat number already exists.");
        }

        Seat seat = Seat.create(request.seatNumber());
        Seat savedSeat = seatRepository.save(seat);

        return SeatResponse.from(savedSeat);
    }
}
