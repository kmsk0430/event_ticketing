package com.eventticketing.domain.reservation;

import com.eventticketing.domain.event.EventScheduleRepository;
import com.eventticketing.domain.member.MemberRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeat;
import com.eventticketing.domain.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.domain.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.dto.reservation.ReservationHoldRequest;
import com.eventticketing.dto.reservation.ReservationResponse;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class ReservationConcurrencyExperimentService {

    private final ReservationRepository reservationRepository;
    private final MemberRepository memberRepository;
    private final EventScheduleRepository eventScheduleRepository;
    private final ScheduleSeatRepository scheduleSeatRepository;

    public ReservationResponse holdWithConditionalUpdate(Long memberId, ReservationHoldRequest request) {
        validateMemberAndSchedule(memberId, request.scheduleId());

        int updated = scheduleSeatRepository.holdIfAvailable(
                request.scheduleSeatId(),
                request.scheduleId(),
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        );
        if (updated == 0) {
            if (!scheduleSeatRepository.existsById(request.scheduleSeatId())) {
                throw new IllegalArgumentException("Schedule seat not found.");
            }
            if (!scheduleSeatRepository.existsByIdAndScheduleId(request.scheduleSeatId(), request.scheduleId())) {
                throw new IllegalArgumentException("Schedule seat does not belong to event schedule.");
            }
            throw new IllegalStateException("Schedule seat is not available.");
        }

        validateNoActiveReservation(request);
        return saveHold(memberId, request);
    }

    public ReservationResponse holdWithPessimisticLock(Long memberId, ReservationHoldRequest request) {
        validateMemberAndSchedule(memberId, request.scheduleId());

        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(request.scheduleSeatId())
                .orElseThrow(() -> new IllegalArgumentException("Schedule seat not found."));
        if (!scheduleSeat.getScheduleId().equals(request.scheduleId())) {
            throw new IllegalArgumentException("Schedule seat does not belong to event schedule.");
        }
        if (scheduleSeat.getStatus() != ScheduleSeatStatus.AVAILABLE) {
            throw new IllegalStateException("Schedule seat is not available.");
        }

        validateNoActiveReservation(request);
        scheduleSeat.hold();
        return saveHold(memberId, request);
    }

    private void validateMemberAndSchedule(Long memberId, Long scheduleId) {
        if (!memberRepository.existsById(memberId)) {
            throw new IllegalArgumentException("Member not found.");
        }
        if (!eventScheduleRepository.existsById(scheduleId)) {
            throw new IllegalArgumentException("Event schedule not found.");
        }
    }

    private void validateNoActiveReservation(ReservationHoldRequest request) {
        if (reservationRepository.existsByScheduleIdAndScheduleSeatIdAndStatusIn(
                request.scheduleId(),
                request.scheduleSeatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new IllegalStateException("Schedule seat is not available.");
        }
    }

    private ReservationResponse saveHold(Long memberId, ReservationHoldRequest request) {
        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.scheduleSeatId());
        return ReservationResponse.from(reservationRepository.save(reservation));
    }
}
