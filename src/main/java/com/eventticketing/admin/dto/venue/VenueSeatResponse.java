package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatType;

public record VenueSeatResponse(
        Long id,
        Long venueId,
        String section,
        String rowName,
        String seatNumber,
        Integer x,
        Integer y,
        VenueSeatType seatType,
        boolean active
) {

    public static VenueSeatResponse from(VenueSeat venueSeat) {
        return new VenueSeatResponse(
                venueSeat.getId(),
                venueSeat.getVenueId(),
                venueSeat.getSection(),
                venueSeat.getRowName(),
                venueSeat.getSeatNumber(),
                venueSeat.getX(),
                venueSeat.getY(),
                venueSeat.getSeatType(),
                venueSeat.isActive()
        );
    }
}
