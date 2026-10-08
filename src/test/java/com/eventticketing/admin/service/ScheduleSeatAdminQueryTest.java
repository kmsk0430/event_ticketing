package com.eventticketing.admin.service;

import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.venue.VenueSeatRepository;
import com.eventticketing.global.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduleSeatAdminQueryTest {
    @Test
    void adminQueryDoesNotRequireBookableOrFutureSchedule() {
        var seats = mock(ScheduleSeatRepository.class);
        var schedules = mock(EventScheduleRepository.class);
        var service = new ScheduleSeatAdminService(seats, schedules, mock(VenueSeatRepository.class));
        when(schedules.existsById(13L)).thenReturn(true);
        when(seats.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(13L)).thenReturn(List.of());
        assertThat(service.getSeats(13L)).isEmpty();
        verify(schedules).existsById(13L);
        verifyNoMoreInteractions(schedules);
        verify(seats).findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(13L);
    }
    @Test
    void missingScheduleIsRejectedBeforeSeatQuery() {
        var seats = mock(ScheduleSeatRepository.class);
        var schedules = mock(EventScheduleRepository.class);
        var service = new ScheduleSeatAdminService(seats, schedules, mock(VenueSeatRepository.class));
        assertThatThrownBy(() -> service.getSeats(999L)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(seats);
    }
}
