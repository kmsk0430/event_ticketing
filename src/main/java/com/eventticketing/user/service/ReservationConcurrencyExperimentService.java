package com.eventticketing.user.service;

import java.time.LocalDateTime;
import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.reservation.ReservationStatus;

import com.eventticketing.core.reservation.Reservation;

import com.eventticketing.core.reservation.ReservationRepository;

import com.eventticketing.core.event.EventSchedule;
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
                throw new BusinessException(ErrorCode.SCHEDULE_SEAT_MISMATCH, "Schedule seat does not belong to event schedule.");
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
            throw new BusinessException(ErrorCode.SCHEDULE_SEAT_MISMATCH, "Schedule seat does not belong to event schedule.");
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
        // 비교용 API도 시작·비활성 회차에는 HOLD를 만들지 않는다(3차 리뷰 P4). 벤치마크 픽스처는 이벤트 행 없이 회차만 만들므로
        // 사용자 경로의 이벤트 조인 대신 회차 자체의 활성·시작 시각만 본다.
        EventSchedule schedule = eventScheduleRepository.findById(scheduleId)
                .filter(EventSchedule::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.EVENT_SCHEDULE_NOT_FOUND));
        if (!schedule.getStartsAt().isAfter(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.EVENT_SCHEDULE_CLOSED);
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
