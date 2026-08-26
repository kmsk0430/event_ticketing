package com.eventticketing.core.payment;

public interface EventSalesProjection extends SalesTotalProjection {
    Long getEventId();
    String getEventTitle();
}
