package com.eventticketing.core.payment;

import java.time.LocalDateTime;

public interface ScheduleSalesProjection extends SalesTotalProjection {
    Long getScheduleId();
    Long getEventId();
    String getEventTitle();
    LocalDateTime getStartsAt();
}
