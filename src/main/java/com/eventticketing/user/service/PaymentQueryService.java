package com.eventticketing.user.service;

import com.eventticketing.global.exception.BusinessException;
import com.eventticketing.global.response.ErrorCode;

import com.eventticketing.core.payment.Payment;

import com.eventticketing.core.payment.PaymentRepository;

import com.eventticketing.core.reservation.Reservation;
import com.eventticketing.user.service.ReservationDisplayResolver;
import com.eventticketing.core.reservation.ReservationRepository;
import com.eventticketing.user.dto.payment.PaymentResponse;
import com.eventticketing.user.dto.payment.PaymentSummaryResponse;
import com.eventticketing.user.dto.reservation.ReservationDisplay;
import com.eventticketing.global.response.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentQueryService {

    private final PaymentRepository paymentRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationDisplayResolver reservationDisplayResolver;

    public PageResponse<PaymentSummaryResponse> getMyPayments(Long memberId, Pageable pageable) {
        Page<Payment> payments = paymentRepository.findAllByMemberId(memberId, pageable);

        List<Long> reservationIds = payments.getContent().stream()
                .map(Payment::getReservationId)
                .distinct()
                .toList();
        Map<Long, Reservation> reservations = reservationRepository.findAllById(reservationIds).stream()
                .collect(Collectors.toMap(Reservation::getId, Function.identity()));
        Map<Long, ReservationDisplay> displays =
                reservationDisplayResolver.resolve(List.copyOf(reservations.values()));

        return PageResponse.from(payments.map(payment -> {
            Reservation reservation = reservations.get(payment.getReservationId());
            ReservationDisplay display = reservation == null ? null : displays.get(reservation.getId());
            return PaymentSummaryResponse.of(payment, display);
        }));
    }

    public PaymentResponse getPayment(Long memberId, Long paymentId) {
        Payment payment = paymentRepository.findByIdAndMemberId(paymentId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));

        return PaymentResponse.from(payment);
    }
}
