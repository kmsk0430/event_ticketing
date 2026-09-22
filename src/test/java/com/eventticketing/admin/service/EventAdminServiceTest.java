package com.eventticketing.admin.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.admin.dto.event.EventCreateRequest;
import com.eventticketing.admin.dto.event.EventResponse;
import com.eventticketing.admin.dto.event.EventScheduleCreateRequest;
import com.eventticketing.admin.dto.event.EventScheduleResponse;
import com.eventticketing.admin.dto.event.EventScheduleUpdateRequest;
import com.eventticketing.admin.dto.event.EventUpdateRequest;
import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatRepository;
import com.eventticketing.core.venue.VenueSeatType;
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
class EventAdminServiceTest {

    @Autowired
    private EventAdminService eventAdminService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private VenueSeatRepository venueSeatRepository;

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @DisplayName("이벤트 생성에 성공한다")
    @Test
    void eventCreate_success() {
        //given
        Venue venue = createVenue();
        EventCreateRequest request = EventCreateRequest.builder()
                .venueId(venue.getId())
                .title("Spring Concert")
                .build();

        //when
        EventResponse response = eventAdminService.create(request);

        //then
        Event event = eventRepository.findById(response.id()).orElseThrow();

        assertThat(event.getVenueId()).isEqualTo(venue.getId());
        assertThat(event.getTitle()).isEqualTo("Spring Concert");
    }

    @DisplayName("이벤트 스케줄 생성에 성공하고 장소 좌석을 스케줄 좌석으로 복사한다")
    @Test
    void eventScheduleCreate_success() {
        //given
        Venue venue = createVenue();
        createVenueSeat(venue.getId(), "1");
        createVenueSeat(venue.getId(), "2");
        EventResponse event = createEvent(venue.getId());
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventScheduleCreateRequest request = EventScheduleCreateRequest.builder()
                .eventId(event.id())
                .startsAt(startsAt)
                .endsAt(startsAt.plusHours(2))
                .defaultPrice(12000L)
                .build();

        //when
        EventScheduleResponse response = eventAdminService.createSchedule(request);

        //then
        EventSchedule eventSchedule = eventScheduleRepository.findById(response.id()).orElseThrow();

        assertThat(eventSchedule.getEventId()).isEqualTo(event.id());
        assertThat(eventSchedule.getStartsAt()).isEqualTo(startsAt);
        assertThat(eventSchedule.getEndsAt()).isEqualTo(startsAt.plusHours(2));
        assertThat(scheduleSeatRepository.findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(response.id()))
                .hasSize(2)
                .allSatisfy(scheduleSeat -> assertThat(scheduleSeat.getPrice()).isEqualTo(12000L));
    }

    @DisplayName("존재하지 않는 이벤트의 스케줄 생성은 실패한다")
    @Test
    void eventScheduleCreate_eventNotFound_fail() {
        //given
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventScheduleCreateRequest request = EventScheduleCreateRequest.builder()
                .eventId(999L)
                .startsAt(startsAt)
                .endsAt(startsAt.plusHours(2))
                .defaultPrice(12000L)
                .build();

        //when then
        assertThatThrownBy(() -> eventAdminService.createSchedule(request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Event not found.");
    }

    @DisplayName("종료 시간이 시작 시간보다 빠르면 스케줄 생성에 실패한다")
    @Test
    void eventScheduleCreate_invalidTime_fail() {
        //given
        EventResponse event = createEvent(createVenue().getId());
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventScheduleCreateRequest request = EventScheduleCreateRequest.builder()
                .eventId(event.id())
                .startsAt(startsAt)
                .endsAt(startsAt)
                .defaultPrice(12000L)
                .build();

        //when then
        assertThatThrownBy(() -> eventAdminService.createSchedule(request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Event schedule startsAt must be before endsAt.");
    }

    @DisplayName("회차 생성 후에는 이벤트 공연장을 변경할 수 없다")
    @Test
    void updateEventVenue_afterSchedule_fail() {
        Venue firstVenue = createVenue();
        Venue secondVenue = venueRepository.save(Venue.create("Concert Hall B", "Busan"));
        EventResponse event = createEvent(firstVenue.getId());
        createSchedule(event.id());

        assertThatThrownBy(() -> eventAdminService.update(
                event.id(), new EventUpdateRequest(secondVenue.getId(), "Spring Concert")
        )).isInstanceOf(BusinessException.class)
                .hasMessage("Event venue cannot be changed after a schedule is created.");
    }

    @DisplayName("예약 이력이 있는 회차는 시간을 변경할 수 없다")
    @Test
    void updateSchedule_withReservation_fail() {
        Venue venue = createVenue();
        createVenueSeat(venue.getId(), "1");
        EventResponse event = createEvent(venue.getId());
        EventScheduleResponse schedule = createSchedule(event.id());
        Long scheduleSeatId = scheduleSeatRepository
                .findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(schedule.id()).get(0).getId();
        reservationRepository.save(Reservation.hold(1L, schedule.id(), scheduleSeatId));

        LocalDateTime newStart = LocalDateTime.now().plusDays(3);
        assertThatThrownBy(() -> eventAdminService.updateSchedule(
                schedule.id(), new EventScheduleUpdateRequest(newStart, newStart.plusHours(2))
        )).isInstanceOf(BusinessException.class)
                .hasMessage("Event schedule with reservation history cannot be changed.");
    }

    @DisplayName("예약 이력이 있는 이벤트는 비활성화할 수 없다")
    @Test
    void deactivateEvent_withReservation_fail() {
        Venue venue = createVenue();
        createVenueSeat(venue.getId(), "1");
        EventResponse event = createEvent(venue.getId());
        EventScheduleResponse schedule = createSchedule(event.id());
        Long scheduleSeatId = scheduleSeatRepository
                .findAllByScheduleIdOrderBySectionAscRowNameAscSeatNumberAsc(schedule.id()).get(0).getId();
        reservationRepository.save(Reservation.hold(1L, schedule.id(), scheduleSeatId));

        assertThatThrownBy(() -> eventAdminService.deactivate(event.id()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Event with reservation history cannot be deactivated.");
    }

    private EventScheduleResponse createSchedule(Long eventId) {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        return eventAdminService.createSchedule(EventScheduleCreateRequest.builder()
                .eventId(eventId)
                .startsAt(startsAt)
                .endsAt(startsAt.plusHours(2))
                .defaultPrice(12000L)
                .build());
    }

    private EventResponse createEvent(Long venueId) {
        return eventAdminService.create(EventCreateRequest.builder()
                .venueId(venueId)
                .title("Spring Concert")
                .build());
    }

    private Venue createVenue() {
        return venueRepository.save(Venue.create("Concert Hall A", "Seoul"));
    }

    private VenueSeat createVenueSeat(Long venueId, String seatNumber) {
        return venueSeatRepository.save(VenueSeat.create(
                venueId,
                "A",
                "1",
                seatNumber,
                100,
                80,
                VenueSeatType.NORMAL
        ));
    }
}
