package com.eventticketing.dto.venue;

import com.eventticketing.domain.venue.Venue;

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
