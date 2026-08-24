package com.eventticketing.admin.dto.venue;

import com.eventticketing.core.venue.Venue;

public record VenueResponse(
        Long id,
        String name,
        String address,
        boolean active
) {

    public VenueResponse(Long id, String name, String address) {
        this(id, name, address, true);
    }

    public static VenueResponse from(Venue venue) {
        return new VenueResponse(
                venue.getId(),
                venue.getName(),
                venue.getAddress(),
                venue.isActive()
        );
    }
}
