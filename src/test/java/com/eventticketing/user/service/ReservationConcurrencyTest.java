package com.eventticketing.user.service;

import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.event.EventSchedule;
import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.member.Member;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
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
// 별도 스레드에서 커밋한 데이터도 컨텍스트 종료 시 create-drop으로 정리한다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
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
    private ReservationConcurrencyExperimentService reservationConcurrencyExperimentService;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private EventScheduleRepository eventScheduleRepository;

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @DisplayName("동시에 같은 좌석을 선점하면 한 명만 성공한다")
    @Test
    void onlyOneMemberCanHoldSameSeat() throws InterruptedException {
        //given
        reservationRepository.deleteAllInBatch();
        eventScheduleRepository.deleteAllInBatch();
        scheduleSeatRepository.deleteAllInBatch();
        memberRepository.deleteAllInBatch();

        EventSchedule schedule = eventScheduleRepository.save(createSchedule());
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "A1", 10000L));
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
                    reservationConcurrencyExperimentService.holdWithConditionalUpdate(
                            member.getId(),
                            ReservationHoldRequest.builder()
                                    .scheduleId(schedule.getId())
                                    .scheduleSeatId(scheduleSeat.getId())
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
    }

    private EventSchedule createSchedule() {
        java.time.LocalDateTime startsAt = java.time.LocalDateTime.now().plusDays(1);
        return EventSchedule.create(1L, startsAt, startsAt.plusHours(2));
    }

    private List<Member> createMembers() {
        List<Member> members = new ArrayList<>();

        for (int i = 1; i <= USER_COUNT; i++) {
            members.add(Member.create("member" + i, "1234", "test" + i, "0100000" + i));
        }

        return members;
    }
}
