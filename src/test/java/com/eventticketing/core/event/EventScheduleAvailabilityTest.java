package com.eventticketing.core.event;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.user.service.ScheduleSeatQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EventScheduleAvailabilityTest {
    @Autowired EventRepository events;
    @Autowired EventScheduleRepository schedules;

    @Test
    void parentAndScheduleMustBothBeActive() {
        Event event = events.saveAndFlush(Event.create("availability", 1L));
        EventSchedule schedule = schedules.saveAndFlush(EventSchedule.create(event.getId(),
                LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(2)));
        assertThat(schedules.existsBookableById(schedule.getId())).isTrue();
        event.deactivate();
        events.flush();
        assertThat(schedules.existsBookableById(schedule.getId())).isFalse();
        ScheduleSeatRepository seats = mock(ScheduleSeatRepository.class);
        assertThatThrownBy(() -> new ScheduleSeatQueryService(seats, schedules).getSeats(schedule.getId()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(seats);
        assertThat(schedules.existsBookableById(-1L)).isFalse();
    }
}
