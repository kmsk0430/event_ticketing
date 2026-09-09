package com.eventticketing.core.reservation;

import com.eventticketing.core.payment.PaymentRepository;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ReservationExpireScheduler {

    private static final int EXPIRE_BATCH_SIZE = 100;
    private static final int MAX_BATCHES_PER_RUN = 10;

    private final ReservationRepository reservationRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;
    private final StringRedisTemplate redisTemplate;
    private final PaymentRepository paymentRepository;

    @Scheduled(fixedDelay = 30000)
    @Transactional
    public void expireHolds() {
        for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
            List<Reservation> expiredReservations = reservationRepository.findExpiredHoldsForUpdate(
                    ReservationStatus.HOLD,
                    LocalDateTime.now(),
                    PageRequest.of(0, EXPIRE_BATCH_SIZE)
            );

            if (expiredReservations.isEmpty()) {
                return;
            }

            for (Reservation reservation : expiredReservations) {
                reservation.expire();

                ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(reservation.getScheduleSeatId())
                        .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
                scheduleSeat.available();
                cancelReadyPayments(reservation.getId());

                redisTemplate.delete(holdKey(reservation.getScheduleId(), reservation.getScheduleSeatId()));
            }
        }
    }

    private void cancelReadyPayments(Long reservationId) {
        paymentRepository.findAllByReservationIdAndStatusIn(
                reservationId,
                List.of(PaymentStatus.READY)
        ).forEach(payment -> {
            if (payment.getStatus() == PaymentStatus.READY) {
                payment.cancel();
            }
        });
    }

    private String holdKey(Long scheduleId, Long scheduleSeatId) {
        return "event-ticketing:schedule:%d:schedule-seat:%d:hold".formatted(scheduleId, scheduleSeatId);
    }
}
