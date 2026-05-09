package com.seatflow.seatflow.domain.reservation;

import com.seatflow.seatflow.domain.member.Member;
import com.seatflow.seatflow.domain.member.MemberRepository;
import com.seatflow.seatflow.domain.seat.Seat;
import com.seatflow.seatflow.domain.seat.SeatRepository;
import com.seatflow.seatflow.domain.seat.SeatStatus;
import com.seatflow.seatflow.dto.reservation.ReservationHoldRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("performance")
@ActiveProfiles("test")
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.format_sql=false",
        "spring.datasource.hikari.maximum-pool-size=100"
})
class ReservationConcurrencyTest {

    private static final int USER_COUNT = 5_000;
    private static final int THREAD_POOL_SIZE = 200;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private SeatRepository seatRepository;

    @DisplayName("5000개 동시 요청에서 같은 좌석은 한 명만 선점할 수 있다.")
    @Test
    void onlyOneMemberCanHoldSameSeat() throws InterruptedException {
        //given
        reservationRepository.deleteAllInBatch();
        seatRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();

        Seat seat = seatRepository.save(Seat.create("A1"));
        List<Member> members = memberRepository.saveAll(createMembers());

        ExecutorService executorService = Executors.newFixedThreadPool(THREAD_POOL_SIZE);
        CountDownLatch readyLatch = new CountDownLatch(USER_COUNT);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(USER_COUNT);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();

        for (Member member : members) {
            executorService.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    reservationService.holdWithConditionalUpdate(
                            member.getId(),
                            ReservationHoldRequest.builder()
                                    .seatId(seat.getId())
                                    .build()
                    );
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        readyLatch.await(30, TimeUnit.SECONDS);

        //when
        Instant startedAt = Instant.now();
        startLatch.countDown();
        boolean completed = doneLatch.await(60, TimeUnit.SECONDS);
        Duration elapsed = Duration.between(startedAt, Instant.now());

        executorService.shutdown();
        executorService.awaitTermination(10, TimeUnit.SECONDS);

        //then
        Seat holdSeat = seatRepository.findById(seat.getId()).orElseThrow();

        System.out.printf(
                "concurrency result: users=%d, pool=%d, success=%d, fail=%d, elapsedMillis=%d%n",
                USER_COUNT,
                THREAD_POOL_SIZE,
                successCount.get(),
                failCount.get(),
                elapsed.toMillis()
        );

        assertThat(completed).isTrue();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(failCount.get()).isEqualTo(USER_COUNT - 1);
        assertThat(reservationRepository.count()).isEqualTo(1);
        assertThat(holdSeat.getStatus()).isEqualTo(SeatStatus.HOLD);
    }

    private List<Member> createMembers() {
        List<Member> members = new ArrayList<>();

        for (int i = 1; i <= USER_COUNT; i++) {
            members.add(Member.create("member" + i, "1234", "test" + i, "0100000" + i));
        }

        return members;
    }
}
