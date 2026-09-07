package com.eventticketing.core.payment.ledger;

public interface EventSalesProjection extends SalesTotalProjection {
    Long getEventId();
    String getEventTitle();
}
