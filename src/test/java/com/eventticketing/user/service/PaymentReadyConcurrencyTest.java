package com.eventticketing.user.service;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentStatus;

import com.eventticketing.core.payment.PaymentRepository;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.user.dto.payment.PaymentReadyRequest;
import com.eventticketing.user.dto.payment.PaymentReadyResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
// 별도 스레드에서 커밋한 데이터도 컨텍스트 종료 시 create-drop으로 정리한다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.format_sql=false",
        "spring.datasource.hikari.maximum-pool-size=10"
})
class PaymentReadyConcurrencyTest {

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private ScheduleSeatRepository scheduleSeatRepository;

    @Autowired
    private com.eventticketing.core.event.EventRepository events;
    @Autowired
    private com.eventticketing.core.event.EventScheduleRepository schedules;

    @DisplayName("동일 예약의 동시 결제 준비 요청은 한 결제만 만들고 같은 결과를 반환한다")
    @Test
    void concurrentReady_createsSinglePayment() throws InterruptedException {
        paymentRepository.deleteAllInBatch();
        reservationRepository.deleteAllInBatch();
        scheduleSeatRepository.deleteAllInBatch();

        var event = events.save(com.eventticketing.core.event.Event.create("ready concurrency", 1L));
        var now = java.time.LocalDateTime.now();
        var schedule = schedules.save(com.eventticketing.core.event.EventSchedule.create(event.getId(), now.plusDays(1), now.plusDays(2)));
        ScheduleSeat scheduleSeat = scheduleSeatRepository.save(ScheduleSeat.create(schedule.getId(), "READY-A1", 12000L));
        Reservation reservation = reservationRepository.save(Reservation.hold(1L, schedule.getId(), scheduleSeat.getId()));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        PaymentReadyResponse[] responses = new PaymentReadyResponse[2];

        for (int index = 0; index < responses.length; index++) {
            int responseIndex = index;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    responses[responseIndex] = paymentService.ready(
                            1L, new PaymentReadyRequest(reservation.getId()));
                } catch (Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        assertThat(failure.get()).isNull();
        assertThat(responses[0].paymentId()).isEqualTo(responses[1].paymentId());
        assertThat(responses[0].orderId()).isEqualTo(responses[1].orderId());
        List<Payment> payments = paymentRepository.findAllByReservationIdAndStatusIn(
                reservation.getId(), List.of(PaymentStatus.READY));
        assertThat(payments).hasSize(1);
    }
}
