package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.Venue;

public record VenueResponse(
        Long id,
        String name,
        String address
) {

    public static VenueResponse from(Venue venue) {
        return new VenueResponse(
                venue.getId(),
                venue.getName(),
                venue.getAddress()
        );
    }
}
