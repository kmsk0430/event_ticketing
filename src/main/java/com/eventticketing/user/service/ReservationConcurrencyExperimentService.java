package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.reservation.ReservationStatus;

import com.eventticketing.core.reservation.Reservation;

import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.event.EventScheduleRepository;
import com.eventticketing.core.member.MemberRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeat;
import com.eventticketing.core.scheduleseat.ScheduleSeatRepository;
import com.eventticketing.core.scheduleseat.ScheduleSeatStatus;
import com.eventticketing.user.dto.reservation.ReservationHoldRequest;
import com.eventticketing.user.dto.reservation.ReservationResponse;
import org.springframework.transaction.annotation.Transactional;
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
        if (request.validatedSeatIds().size() != 1 || request.scheduleSeatId() == null) {
            throw new BusinessException(ErrorCode.INVALID_SEAT_SELECTION, "Benchmark endpoint requires one scheduleSeatId.");
        }
        validateMemberAndSchedule(memberId, request.scheduleId());

        int updated = scheduleSeatRepository.holdIfAvailable(
                request.scheduleSeatId(),
                request.scheduleId(),
                ScheduleSeatStatus.AVAILABLE,
                ScheduleSeatStatus.HOLD
        );
        if (updated == 0) {
            if (!scheduleSeatRepository.existsById(request.scheduleSeatId())) {
                throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND);
            }
            if (!scheduleSeatRepository.existsByIdAndScheduleId(request.scheduleSeatId(), request.scheduleId())) {
                throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND, "Schedule seat does not belong to event schedule.");
            }
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
        }

        validateNoActiveReservation(request);
        return saveHold(memberId, request);
    }

    public ReservationResponse holdWithPessimisticLock(Long memberId, ReservationHoldRequest request) {
        if (request.validatedSeatIds().size() != 1 || request.scheduleSeatId() == null) {
            throw new BusinessException(ErrorCode.INVALID_SEAT_SELECTION, "Benchmark endpoint requires one scheduleSeatId.");
        }
        validateMemberAndSchedule(memberId, request.scheduleId());

        ScheduleSeat scheduleSeat = scheduleSeatRepository.findByIdForUpdate(request.scheduleSeatId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND));
        if (!scheduleSeat.getScheduleId().equals(request.scheduleId())) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_FOUND, "Schedule seat does not belong to event schedule.");
        }
        if (scheduleSeat.getStatus() != ScheduleSeatStatus.AVAILABLE) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
        }

        validateNoActiveReservation(request);
        scheduleSeat.hold();
        return saveHold(memberId, request);
    }

    private void validateMemberAndSchedule(Long memberId, Long scheduleId) {
        if (!memberRepository.existsById(memberId)) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        if (!eventScheduleRepository.existsById(scheduleId)) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND);
        }
    }

    private void validateNoActiveReservation(ReservationHoldRequest request) {
        if (reservationRepository.existsByScheduleIdAndScheduleSeatIdAndStatusIn(
                request.scheduleId(),
                request.scheduleSeatId(),
                List.of(ReservationStatus.HOLD, ReservationStatus.RESERVED)
        )) {
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE);
        }
    }

    private ReservationResponse saveHold(Long memberId, ReservationHoldRequest request) {
        Reservation reservation = Reservation.hold(memberId, request.scheduleId(), request.scheduleSeatId());
        return ReservationResponse.from(reservationRepository.save(reservation));
    }
}
