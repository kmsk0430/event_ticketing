package com.eventticketing.admin.service;

import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;

import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatRepository;
import com.eventticketing.core.venue.VenueSeatType;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatCreateRequest;
import com.eventticketing.admin.dto.scheduleseat.ScheduleSeatResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class ScheduleSeatAdminServiceTest {

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @Autowired
    private ScheduleSeatAdminService ScheduleSeatAdminService;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private VenueSeatRepository venueSeatRepository;

    @DisplayName("스케줄 좌석 생성에 성공한다")
    @Test
    void seatCreate_success() {
        //given
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        VenueSeat venueSeat = createVenueSeat("A1");
        ScheduleSeatCreateRequest request = ScheduleSeatCreateRequest.builder()
                .scheduleId(schedule.getId())
                .venueSeatId(venueSeat.getId())
                .price(12000L)
                .build();

        //when
        ScheduleSeatResponse response = ScheduleSeatAdminService.create(request);

        //then
        ScheduleSeat scheduleSeat = scheduleSeatRepository.findById(response.id()).orElseThrow();

        assertThat(scheduleSeat.getScheduleId()).isEqualTo(schedule.getId());
        assertThat(scheduleSeat.getSeatNumber()).isEqualTo("A1");
        assertThat(scheduleSeat.getPrice()).isEqualTo(12000L);
        assertThat(scheduleSeat.getStatus()).isEqualTo(ScheduleSeatStatus.AVAILABLE);
    }

    @DisplayName("같은 스케줄에 중복된 장소 좌석이면 스케줄 좌석 생성에 실패한다")
    @Test
    void seatCreate_duplicate_fail() {
        //given
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        VenueSeat venueSeat = createVenueSeat("A1");
        ScheduleSeatCreateRequest request = ScheduleSeatCreateRequest.builder()
                .scheduleId(schedule.getId())
                .venueSeatId(venueSeat.getId())
                .price(12000L)
                .build();
        ScheduleSeatAdminService.create(request);

        //when, then
        assertThatThrownBy(() -> ScheduleSeatAdminService.create(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Venue seat already exists in event schedule.");
    }

    private EventSchedule createSchedule() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        return EventSchedule.create(1L, startsAt, startsAt.plusHours(2));
    }

    private VenueSeat createVenueSeat(String seatNumber) {
        Venue venue = venueRepository.save(Venue.create("Concert Hall A", "Seoul"));
        return venueSeatRepository.save(VenueSeat.create(
                venue.getId(),
                "A",
                "1",
                seatNumber,
                100,
                80,
                VenueSeatType.NORMAL
        ));
    }
}
