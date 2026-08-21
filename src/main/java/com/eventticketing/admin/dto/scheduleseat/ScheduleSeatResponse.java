package com.eventticketing.admin.dto.scheduleseat;

import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.core.venue.VenueSeatType;

public record ScheduleSeatResponse(
        Long id,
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

    public ScheduleSeatResponse(Long id, Long scheduleId, String seatNumber, ScheduleSeatStatus status) {
        this(id, scheduleId, null, null, null, seatNumber, null, null, null, null, status);
    }

    public static ScheduleSeatResponse from(ScheduleSeat scheduleSeat) {
        return new ScheduleSeatResponse(
                scheduleSeat.getId(),
                scheduleSeat.getScheduleId(),
                scheduleSeat.getVenueSeatId(),
                scheduleSeat.getSection(),
                scheduleSeat.getRowName(),
                scheduleSeat.getSeatNumber(),
                scheduleSeat.getX(),
                scheduleSeat.getY(),
                scheduleSeat.getSeatType(),
                scheduleSeat.getPrice(),
                scheduleSeat.getStatus()
        );
    }
}
