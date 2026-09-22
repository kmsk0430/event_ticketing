package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.global.response.PageResponse;
import com.eventticketing.user.dto.event.EventResponse;
import com.eventticketing.user.dto.event.EventScheduleResponse;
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
class EventQueryServiceTest {

    @Autowired
    private EventQueryService eventQueryService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private VenueRepository venueRepository;

    @DisplayName("이벤트 목록을 페이징으로 조회한다")
    @Test
    void getEvents_success() {
        //given
        Long venueId = createVenue().getId();
        createEventWithTitle(venueId, "Spring Concert");
        createEventWithTitle(venueId, "Summer Festival");
        createEventWithTitle(venueId, "Winter Gala");

        //when
        PageResponse<EventResponse> response = eventQueryService.getEvents(null, PageRequest.of(0, 2));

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
        PageResponse<EventResponse> response = eventQueryService.getEvents("spring", PageRequest.of(0, 10));

        //then
        assertThat(response.content()).hasSize(1);
        assertThat(response.content().get(0).title()).isEqualTo("Spring Concert");
    }

    @DisplayName("이벤트 단건 조회에 성공한다")
    @Test
    void getEvent_success() {
        //given
        Long venueId = createVenue().getId();
        Event created = createEventWithTitle(venueId, "Spring Concert");

        //when
        EventResponse response = eventQueryService.getEvent(created.getId());

        //then
        assertThat(response.id()).isEqualTo(created.getId());
        assertThat(response.title()).isEqualTo("Spring Concert");
        assertThat(response.venueId()).isEqualTo(venueId);
    }

    @DisplayName("존재하지 않는 이벤트 단건 조회는 실패한다")
    @Test
    void getEvent_notFound_fail() {
        //when then
        assertThatThrownBy(() -> eventQueryService.getEvent(999L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_NOT_FOUND);
    }

    @DisplayName("종료된 회차를 제외하고 회차 목록을 조회한다")
    @Test
    void getSchedules_excludeEnded_success() {
        //given
        Event event = createEventWithTitle(createVenue().getId(), "Spring Concert");
        LocalDateTime now = LocalDateTime.now();
        eventScheduleRepository.save(EventSchedule.create(event.getId(), now.minusDays(2), now.minusDays(1)));
        eventScheduleRepository.save(EventSchedule.create(event.getId(), now.plusDays(1), now.plusDays(1).plusHours(2)));

        //when
        List<EventScheduleResponse> response = eventQueryService.getSchedules(event.getId(), false);

        //then
        assertThat(response).hasSize(1);
        assertThat(response.get(0).startsAt()).isAfter(now);
    }

    @DisplayName("종료된 회차를 포함하여 회차 목록을 시작일 순으로 조회한다")
    @Test
    void getSchedules_includeEnded_success() {
        //given
        Event event = createEventWithTitle(createVenue().getId(), "Spring Concert");
        LocalDateTime now = LocalDateTime.now();
        eventScheduleRepository.save(EventSchedule.create(event.getId(), now.plusDays(1), now.plusDays(1).plusHours(2)));
        eventScheduleRepository.save(EventSchedule.create(event.getId(), now.minusDays(2), now.minusDays(1)));

        //when
        List<EventScheduleResponse> response = eventQueryService.getSchedules(event.getId(), true);

        //then
        assertThat(response).hasSize(2);
        assertThat(response.get(0).startsAt()).isBefore(response.get(1).startsAt());
    }

    @DisplayName("존재하지 않는 이벤트의 회차 목록 조회는 실패한다")
    @Test
    void getSchedules_eventNotFound_fail() {
        //when then
        assertThatThrownBy(() -> eventQueryService.getSchedules(999L, false))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_NOT_FOUND);
    }

    @DisplayName("회차 단건 조회에 성공한다")
    @Test
    void getSchedule_success() {
        //given
        Event event = createEventWithTitle(createVenue().getId(), "Spring Concert");
        LocalDateTime startsAt = LocalDateTime.now().plusDays(1);
        EventSchedule saved = eventScheduleRepository.save(
                EventSchedule.create(event.getId(), startsAt, startsAt.plusHours(2)));

        //when
        EventScheduleResponse response = eventQueryService.getSchedule(saved.getId());

        //then
        assertThat(response.id()).isEqualTo(saved.getId());
        assertThat(response.eventId()).isEqualTo(event.getId());
    }

    @DisplayName("존재하지 않는 회차 단건 조회는 실패한다")
    @Test
    void getSchedule_notFound_fail() {
        //when then
        assertThatThrownBy(() -> eventQueryService.getSchedule(999L))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
    }

    // 조회 전용 서비스 테스트라 픽스처는 admin 서비스가 아니라 repository로 직접 만든다.
    private Event createEventWithTitle(Long venueId, String title) {
        return eventRepository.save(Event.create(title, venueId));
    }

    private Venue createVenue() {
        return venueRepository.save(Venue.create("Concert Hall A", "Seoul"));
    }
}
