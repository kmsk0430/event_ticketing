package com.eventticketing.admin.service;

import com.eventticketing.global.exception.BusinessException;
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
import com.eventticketing.admin.dto.scheduleseat.SectionPriceUpdateResponse;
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
    private ScheduleSeatAdminService scheduleSeatAdminService;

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
        ScheduleSeatResponse response = scheduleSeatAdminService.create(request);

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
        scheduleSeatAdminService.create(request);

        //when, then
        assertThatThrownBy(() -> scheduleSeatAdminService.create(request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Venue seat already exists in event schedule.");
    }

    @DisplayName("구역 좌석 가격을 일괄 변경하되 AVAILABLE 좌석만 바꾸고 건너뛴 수를 반환한다")
    @Test
    void updateSectionPrice_onlyAvailable_success() {
        //given
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat available = scheduleSeatRepository.save(
                ScheduleSeat.createFromVenueSeat(schedule.getId(), createVenueSeat("A1"), 12000L));
        ScheduleSeat held = scheduleSeatRepository.save(
                ScheduleSeat.createFromVenueSeat(schedule.getId(), createVenueSeat("A2"), 12000L));
        held.hold();
        scheduleSeatRepository.saveAndFlush(held);

        //when
        SectionPriceUpdateResponse response =
                scheduleSeatAdminService.updateSectionPrice(schedule.getId(), "A", 20000L);

        //then
        assertThat(response.updatedCount()).isEqualTo(1);
        assertThat(response.skippedCount()).isEqualTo(1);
        assertThat(scheduleSeatRepository.findById(available.getId()).orElseThrow().getPrice()).isEqualTo(20000L);
        assertThat(scheduleSeatRepository.findById(held.getId()).orElseThrow().getPrice()).isEqualTo(12000L);
    }

    @DisplayName("존재하지 않는 구역의 가격 변경은 실패한다")
    @Test
    void updateSectionPrice_sectionNotFound_fail() {
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());

        assertThatThrownBy(() -> scheduleSeatAdminService.updateSectionPrice(schedule.getId(), "Z", 20000L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Schedule seat section not found.");
    }

    @DisplayName("좌석 한 개의 가격 변경에 성공한다")
    @Test
    void updateSeatPrice_success() {
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat seat = scheduleSeatRepository.save(
                ScheduleSeat.createFromVenueSeat(schedule.getId(), createVenueSeat("A1"), 12000L));

        ScheduleSeatResponse response = scheduleSeatAdminService.updateSeatPrice(seat.getId(), 15000L);

        assertThat(response.price()).isEqualTo(15000L);
        assertThat(scheduleSeatRepository.findById(seat.getId()).orElseThrow().getPrice()).isEqualTo(15000L);
    }

    @DisplayName("AVAILABLE이 아닌 좌석의 가격 변경은 거절한다")
    @Test
    void updateSeatPrice_notAvailable_fail() {
        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat seat = scheduleSeatRepository.save(
                ScheduleSeat.createFromVenueSeat(schedule.getId(), createVenueSeat("A1"), 12000L));
        seat.hold();
        scheduleSeatRepository.saveAndFlush(seat);

        assertThatThrownBy(() -> scheduleSeatAdminService.updateSeatPrice(seat.getId(), 15000L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Only available schedule seat price can be changed.");
        assertThat(scheduleSeatRepository.findById(seat.getId()).orElseThrow().getPrice()).isEqualTo(12000L);
    }

    @DisplayName("존재하지 않는 좌석의 가격 변경은 실패한다")
    @Test
    void updateSeatPrice_notFound_fail() {
        assertThatThrownBy(() -> scheduleSeatAdminService.updateSeatPrice(999999L, 15000L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Schedule seat not found.");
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
