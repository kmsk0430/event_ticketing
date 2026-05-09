package com.seatflow.seatflow.domain.seat;

import com.seatflow.seatflow.dto.seat.SeatCreateRequest;
import com.seatflow.seatflow.dto.seat.SeatResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@Transactional
@SpringBootTest
class SeatServiceTest {

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private SeatService seatService;

    @DisplayName("좌석 생성에 성공한다.")
    @Test
    void seatCreate_success() {
        //given
        SeatCreateRequest request = SeatCreateRequest.builder()
                .seatNumber("A1")
                .build();

        //when
        SeatResponse response = seatService.create(request);

        //then
        Seat seat = seatRepository.findById(response.id()).orElseThrow();

        assertThat(seat.getSeatNumber()).isEqualTo("A1");
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
    }

    @DisplayName("중복된 좌석 번호로 좌석 생성에 실패한다.")
    @Test
    void seatCreate_duplicate_fail() {
        //given
        SeatCreateRequest request = SeatCreateRequest.builder()
                .seatNumber("A1")
                .build();
        seatService.create(request);

        //when, then
        assertThatThrownBy(() -> seatService.create(request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Seat number already exists.");
    }
}
