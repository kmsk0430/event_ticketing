package com.eventticketing.domain.event;

import com.eventticketing.dto.event.EventCreateRequest;
import com.eventticketing.dto.event.EventResponse;
import com.eventticketing.dto.event.EventScheduleCreateRequest;
import com.eventticketing.dto.event.EventScheduleResponse;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.venue.Venue;
import com.eventticketing.domain.venue.VenueRepository;
import com.eventticketing.domain.venue.VenueSeat;
import com.eventticketing.domain.venue.VenueSeatRepository;
import com.eventticketing.domain.venue.VenueSeatType;
import com.eventticketing.global.response.PageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class EventServiceTest {

    @Autowired
    private EventService eventService;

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
        EventResponse response = eventService.create(request);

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
        EventScheduleResponse response = eventService.createSchedule(request);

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
        assertThatThrownBy(() -> eventService.createSchedule(request))
                .isInstanceOf(IllegalArgumentException.class)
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
        assertThatThrownBy(() -> eventService.createSchedule(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event schedule startsAt must be before endsAt.");
    }

    @DisplayName("이벤트 목록을 페이징으로 조회한다")
    @Test
    void getEvents_success() {
        //given
        Long venueId = createVenue().getId();
        createEventWithTitle(venueId, "Spring Concert");
        createEventWithTitle(venueId, "Summer Festival");
        createEventWithTitle(venueId, "Winter Gala");

        //when
        PageResponse<EventResponse> response = eventService.getEvents(null, PageRequest.of(0, 2));

        //then
        assertThat(response.content()).hasSize(2);
        assertThat(response.totalElements()).isEqualTo(3);
        assertThat(response.totalPages()).isEqualTo(2);
        assertThat(response.hasNext()).isTrue();
    }

    @DisplayName("이벤트 제목으로 검색한다")
    @Test
    void getEvents_searchByTitle_success() {
        //given
        Long venueId = createVenue().getId();
        createEventWithTitle(venueId, "Spring Concert");
        createEventWithTitle(venueId, "Summer Festival");

        //when
        PageResponse<EventResponse> response = eventService.getEvents("spring", PageRequest.of(0, 10));

        //then
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).title()).isEqualTo("Spring Concert");
    }

    @DisplayName("이벤트 단건 조회에 성공한다")
    @Test
    void getEvent_success() {
        //given
        Long venueId = createVenue().getId();
        EventResponse created = createEvent(venueId);

        //when
        EventResponse response = eventService.getEvent(created.id());

        //then
        assertThat(response.id()).isEqualTo(created.id());
        assertThat(response.title()).isEqualTo("Spring Concert");
        assertThat(response.venueId()).isEqualTo(venueId);
    }

    @DisplayName("존재하지 않는 이벤트 단건 조회는 실패한다")
    @Test
    void getEvent_notFound_fail() {
        //when then
        assertThatThrownBy(() -> eventService.getEvent(999L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event not found.");
    }

    @DisplayName("종료된 회차를 제외하고 회차 목록을 조회한다")
    @Test
    void getSchedules_excludeEnded_success() {
        //given
        EventResponse event = createEvent(createVenue().getId());
        LocalDateTime now = LocalDateTime.now();
        eventScheduleRepository.save(EventSchedule.create(event.id(), now.minusDays(2), now.minusDays(1)));
        eventScheduleRepository.save(EventSchedule.create(event.id(), now.plusDays(1), now.plusDays(1).plusHours(2)));

        //when
        List<EventScheduleResponse> response = eventService.getSchedules(event.id(), false);

        //then
        assertThat(response).hasSize(1);
        assertThat(response.get(0).startsAt()).isAfter(now);
    }

    @DisplayName("종료된 회차를 포함하여 회차 목록을 시작일 순으로 조회한다")
    @Test
    void getSchedules_includeEnded_success() {
        //given
        EventResponse event = createEvent(createVenue().getId());
        LocalDateTime now = LocalDateTime.now();
        eventScheduleRepository.save(EventSchedule.create(event.id(), now.plusDays(1), now.plusDays(1).plusHours(2)));
        eventScheduleRepository.save(EventSchedule.create(event.id(), now.minusDays(2), now.minusDays(1)));

        //when
        List<EventScheduleResponse> response = eventService.getSchedules(event.id(), true);

        //then
        assertThat(response).hasSize(2);
        assertThat(response.get(0).startsAt()).isBefore(response.get(1).startsAt());
    }

    @DisplayName("존재하지 않는 이벤트의 회차 목록 조회는 실패한다")
    @Test
    void getSchedules_eventNotFound_fail() {
        //when then
        assertThatThrownBy(() -> eventService.getSchedules(999L, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event not found.");
    }

    @DisplayName("회차 단건 조회에 성공한다")
    @Test
    void getSchedule_success() {
        //given
        EventResponse event = createEvent(createVenue().getId());
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventSchedule saved = eventScheduleRepository.save(
                EventSchedule.create(event.id(), startsAt, startsAt.plusHours(2)));

        //when
        EventScheduleResponse response = eventService.getSchedule(saved.getId());

        //then
        assertThat(response.id()).isEqualTo(saved.getId());
        assertThat(response.eventId()).isEqualTo(event.id());
    }

    @DisplayName("존재하지 않는 회차 단건 조회는 실패한다")
    @Test
    void getSchedule_notFound_fail() {
        //when then
        assertThatThrownBy(() -> eventService.getSchedule(999L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event schedule not found.");
    }

    private EventResponse createEventWithTitle(Long venueId, String title) {
        return eventService.create(EventCreateRequest.builder()
                .venueId(venueId)
                .title(title)
                .build());
    }

    private EventResponse createEvent(Long venueId) {
        return eventService.create(EventCreateRequest.builder()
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
