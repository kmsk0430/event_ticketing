package com.eventticketing.admin.service;

import com.eventticketing.admin.dto.venue.VenueSeatBatchDeleteRequest;
import com.eventticketing.global.response.ErrorCode;
import com.eventticketing.admin.dto.venue.VenueSeatBatchUpdateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatBatchCreateRequest;
import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.core.venue.Venue;
import com.eventticketing.core.venue.VenueSeat;
import com.eventticketing.core.venue.VenueSeatType;

import com.eventticketing.core.venue.VenueRepository;
import com.eventticketing.core.venue.VenueSeatRepository;

import com.eventticketing.admin.dto.venue.VenueCreateRequest;
import com.eventticketing.admin.dto.venue.VenueResponse;
import com.eventticketing.admin.dto.venue.VenueSeatBulkCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatCreateRequest;
import com.eventticketing.admin.dto.venue.VenueSeatResponse;
import com.eventticketing.admin.dto.venue.VenueUpdateRequest;
import com.eventticketing.core.event.Event;
import com.eventticketing.core.event.EventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class VenueAdminServiceTest {

    @Autowired
    private VenueAdminService venueService;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private VenueSeatRepository venueSeatRepository;

    @Autowired
    private EventRepository eventRepository;

    @DisplayName("장소 생성에 성공한다")
    @Test
    void venueCreate_success() {
        //given
        VenueCreateRequest request = VenueCreateRequest.builder()
                .name("Concert Hall A")
                .address("Seoul")
                .build();

        //when
        VenueResponse response = venueService.create(request);

        //then
        Venue venue = venueRepository.findById(response.id()).orElseThrow();

        assertThat(venue.getName()).isEqualTo("Concert Hall A");
        assertThat(venue.getAddress()).isEqualTo("Seoul");
    }

    @DisplayName("장소 좌석 단건 생성에 성공한다")
    @Test
    void venueSeatCreate_success() {
        //given
        VenueResponse venue = createVenue();
        VenueSeatCreateRequest request = VenueSeatCreateRequest.builder()
                .section("A")
                .rowName("1")
                .seatNumber("1")
                .x(100)
                .y(80)
                .seatType(VenueSeatType.NORMAL)
                .build();

        //when
        VenueSeatResponse response = venueService.createSeat(venue.id(), request);

        //then
        VenueSeat venueSeat = venueSeatRepository.findById(response.id()).orElseThrow();

        assertThat(venueSeat.getVenueId()).isEqualTo(venue.id());
        assertThat(venueSeat.getSection()).isEqualTo("A");
        assertThat(venueSeat.getRowName()).isEqualTo("1");
        assertThat(venueSeat.getSeatNumber()).isEqualTo("1");
        assertThat(venueSeat.getX()).isEqualTo(100);
        assertThat(venueSeat.getY()).isEqualTo(80);
        assertThat(venueSeat.getSeatType()).isEqualTo(VenueSeatType.NORMAL);
        assertThat(venueSeat.isActive()).isTrue();
    }

    @DisplayName("존재하지 않는 장소의 좌석 생성은 실패한다")
    @Test
    void venueSeatCreate_missingVenue_fail() {
        //given
        VenueSeatCreateRequest request = VenueSeatCreateRequest.builder()
                .section("A")
                .rowName("1")
                .seatNumber("1")
                .x(100)
                .y(80)
                .seatType(VenueSeatType.NORMAL)
                .build();

        //when then
        assertThatThrownBy(() -> venueService.createSeat(999L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Venue not found.");
    }

    @DisplayName("중복된 장소 좌석 생성은 실패한다")
    @Test
    void venueSeatCreate_duplicate_fail() {
        //given
        VenueResponse venue = createVenue();
        VenueSeatCreateRequest request = VenueSeatCreateRequest.builder()
                .section("A")
                .rowName("1")
                .seatNumber("1")
                .x(100)
                .y(80)
                .seatType(VenueSeatType.NORMAL)
                .build();
        venueService.createSeat(venue.id(), request);

        //when then
        assertThatThrownBy(() -> venueService.createSeat(venue.id(), request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Venue seat already exists.");
    }

    @DisplayName("장소 좌석 벌크 생성에 성공한다")
    @Test
    void venueSeatBulkCreate_success() {
        //given
        VenueResponse venue = createVenue();
        VenueSeatBulkCreateRequest request = VenueSeatBulkCreateRequest.builder()
                .section("A")
                .rowName("1")
                .startNumber(1)
                .endNumber(3)
                .startX(100)
                .startY(80)
                .gapX(28)
                .seatType(VenueSeatType.NORMAL)
                .build();

        //when
        List<VenueSeatResponse> responses = venueService.createSeats(venue.id(), request);

        //then
        assertThat(responses).hasSize(3);
        assertThat(responses).extracting(VenueSeatResponse::seatNumber)
                .containsExactly("1", "2", "3");
        assertThat(responses).extracting(VenueSeatResponse::x)
                .containsExactly(100, 128, 156);
    }

    @DisplayName("좌석 벌크 생성 범위가 잘못되면 실패한다")
    @Test
    void venueSeatBulkCreate_invalidRange_fail() {
        //given
        VenueResponse venue = createVenue();
        VenueSeatBulkCreateRequest request = VenueSeatBulkCreateRequest.builder()
                .section("A")
                .rowName("1")
                .startNumber(5)
                .endNumber(3)
                .startX(100)
                .startY(80)
                .gapX(28)
                .seatType(VenueSeatType.NORMAL)
                .build();

        //when then
        assertThatThrownBy(() -> venueService.createSeats(venue.id(), request))
                .isInstanceOf(BusinessException.class)
                .hasMessage("startNumber must be less than or equal to endNumber.");
    }

    @DisplayName("장소 좌석 목록 조회에 성공한다")
    @Test
    void getVenueSeats_success() {
        //given
        VenueResponse venue = createVenue();
        venueService.createSeats(venue.id(), VenueSeatBulkCreateRequest.builder()
                .section("A")
                .rowName("1")
                .startNumber(1)
                .endNumber(2)
                .startX(100)
                .startY(80)
                .gapX(28)
                .seatType(VenueSeatType.NORMAL)
                .build());

        //when
        List<VenueSeatResponse> responses = venueService.getSeats(venue.id());

        //then
        assertThat(responses).hasSize(2);
        assertThat(responses).extracting(VenueSeatResponse::seatNumber)
                .containsExactly("1", "2");
    }

    @DisplayName("공연장 정보를 수정한다")
    @Test
    void updateVenue_success() {
        VenueResponse venue = createVenue();

        VenueResponse response = venueService.update(venue.id(), new VenueUpdateRequest("Concert Hall B", "Busan"));

        assertThat(response.name()).isEqualTo("Concert Hall B");
        assertThat(response.address()).isEqualTo("Busan");
    }

    @DisplayName("활성 이벤트가 있는 공연장은 비활성화할 수 없다")
    @Test
    void deactivateVenue_activeEvent_fail() {
        VenueResponse venue = createVenue();
        eventRepository.save(Event.create("Spring Concert", venue.id()));

        assertThatThrownBy(() -> venueService.deactivate(venue.id()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Venue with active events cannot be deactivated.");
    }

    private VenueResponse createVenue() {
        return venueService.create(VenueCreateRequest.builder()
                .name("Concert Hall A")
                .address("Seoul")
                .build());
    }

    @DisplayName("좌석 목록 원자 생성은 요청 안 중복이 있으면 409로 거절하고 아무것도 저장하지 않는다")
    @Test
    void createSeatsBatch_duplicateInRequest_fail() {
        Venue venue = venueRepository.save(Venue.create("Batch Hall", "Seoul"));
        VenueSeatBatchCreateRequest request = new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.NORMAL),
                new VenueSeatCreateRequest("A", "1", "1", 96, 80, VenueSeatType.NORMAL)
        ));

        assertThatThrownBy(() -> venueService.createSeatsBatch(venue.getId(), request))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VENUE_SEAT_ALREADY_EXISTS)
                .hasMessageContaining("seats[1]");
        assertThat(venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venue.getId())).isEmpty();
    }

    @DisplayName("좌석 목록 원자 생성은 기존 좌석과 겹치면 index와 위치를 알려 주고, 정상이면 전부 저장한다")
    @Test
    void createSeatsBatch_existingDuplicateAndSuccess() {
        Venue venue = venueRepository.save(Venue.create("Batch Hall", "Seoul"));
        venueService.createSeat(venue.getId(), new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.NORMAL));

        assertThatThrownBy(() -> venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "2", 96, 80, VenueSeatType.NORMAL),
                new VenueSeatCreateRequest("A", "1", "1", 132, 80, VenueSeatType.NORMAL)))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VENUE_SEAT_ALREADY_EXISTS)
                .hasMessageContaining("seats[1] A/1/1");

        List<VenueSeatResponse> created = venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "2", 96, 80, VenueSeatType.VIP),
                new VenueSeatCreateRequest("A", "2", "1", 60, 112, VenueSeatType.NORMAL))));

        assertThat(created).hasSize(2);
        assertThat(venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venue.getId())).hasSize(3);
    }

    @DisplayName("좌석 목록 원자 수정은 좌표·등급·비활성화를 한 번에 적용한다")
    @Test
    void updateSeatsBatch_success() {
        Venue venue = venueRepository.save(Venue.create("Batch Hall", "Seoul"));
        List<VenueSeatResponse> seats = venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.NORMAL),
                new VenueSeatCreateRequest("A", "1", "2", 96, 80, VenueSeatType.NORMAL))));

        List<VenueSeatResponse> updated = venueService.updateSeatsBatch(venue.getId(), new VenueSeatBatchUpdateRequest(List.of(
                new VenueSeatBatchUpdateRequest.Item(seats.get(0).id(), "A", "1", "1", 60, 144, VenueSeatType.VIP, null),
                new VenueSeatBatchUpdateRequest.Item(seats.get(1).id(), "A", "1", "2", 96, 144, VenueSeatType.NORMAL, false))));

        assertThat(updated).extracting(VenueSeatResponse::y).containsExactly(144, 144);
        VenueSeat first = venueSeatRepository.findById(seats.get(0).id()).orElseThrow();
        VenueSeat second = venueSeatRepository.findById(seats.get(1).id()).orElseThrow();
        assertThat(first.getSeatType()).isEqualTo(VenueSeatType.VIP);
        assertThat(first.isActive()).isTrue();
        assertThat(second.isActive()).isFalse();
    }

    @DisplayName("좌석 목록 원자 수정은 수정 결과가 다른 좌석과 겹치거나 남의 공연장 좌석이면 거절한다")
    @Test
    void updateSeatsBatch_conflicts_fail() {
        Venue venue = venueRepository.save(Venue.create("Batch Hall", "Seoul"));
        Venue other = venueRepository.save(Venue.create("Other Hall", "Busan"));
        List<VenueSeatResponse> seats = venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.NORMAL),
                new VenueSeatCreateRequest("A", "1", "2", 96, 80, VenueSeatType.NORMAL))));
        VenueSeatResponse foreign = venueService.createSeat(other.getId(),
                new VenueSeatCreateRequest("B", "1", "1", 60, 80, VenueSeatType.NORMAL));

        // 1번 좌석의 번호를 2로 바꾸면 수정하지 않은 2번 좌석과 겹친다.
        assertThatThrownBy(() -> venueService.updateSeatsBatch(venue.getId(), new VenueSeatBatchUpdateRequest(List.of(
                new VenueSeatBatchUpdateRequest.Item(seats.get(0).id(), "A", "1", "2", 60, 80, VenueSeatType.NORMAL, null)))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VENUE_SEAT_ALREADY_EXISTS);

        assertThatThrownBy(() -> venueService.updateSeatsBatch(venue.getId(), new VenueSeatBatchUpdateRequest(List.of(
                new VenueSeatBatchUpdateRequest.Item(foreign.id(), "B", "1", "1", 60, 80, VenueSeatType.NORMAL, null)))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VENUE_SEAT_NOT_FOUND);
        assertThat(venueSeatRepository.findById(seats.get(0).id()).orElseThrow().getSeatNumber()).isEqualTo("1");
    }

    @DisplayName("좌석 일괄 삭제는 같은 공연장 좌석만 지우고, 지운 이름은 다시 만들 수 있다")
    @Test
    void deleteSeatsBatch_successAndRecreate() {
        Venue venue = venueRepository.save(Venue.create("Delete Hall", "Seoul"));
        Venue other = venueRepository.save(Venue.create("Other Hall", "Busan"));
        List<VenueSeatResponse> seats = venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.NORMAL),
                new VenueSeatCreateRequest("A", "1", "2", 96, 80, VenueSeatType.NORMAL))));
        VenueSeatResponse foreign = venueService.createSeat(other.getId(),
                new VenueSeatCreateRequest("B", "1", "1", 60, 80, VenueSeatType.NORMAL));

        assertThatThrownBy(() -> venueService.deleteSeatsBatch(venue.getId(),
                new VenueSeatBatchDeleteRequest(List.of(seats.get(0).id(), foreign.id()))))
                .isInstanceOf(BusinessException.class)
                .hasFieldOrPropertyWithValue("errorCode", ErrorCode.VENUE_SEAT_NOT_FOUND);
        assertThat(venueSeatRepository.findAllByVenueIdOrderBySectionAscRowNameAscSeatNumberAsc(venue.getId())).hasSize(2);

        int deleted = venueService.deleteSeatsBatch(venue.getId(), new VenueSeatBatchDeleteRequest(List.of(seats.get(0).id())));

        assertThat(deleted).isEqualTo(1);
        assertThat(venueSeatRepository.findById(seats.get(0).id())).isEmpty();
        // 지운 이름(A/1/1)을 같은 자리에 다시 만들 수 있다
        assertThat(venueService.createSeatsBatch(venue.getId(), new VenueSeatBatchCreateRequest(List.of(
                new VenueSeatCreateRequest("A", "1", "1", 60, 80, VenueSeatType.VIP))))).hasSize(1);
    }
}
