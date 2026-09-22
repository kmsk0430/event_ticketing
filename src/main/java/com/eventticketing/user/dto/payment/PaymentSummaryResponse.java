package com.eventticketing.user.dto.payment;

import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.client.TossCardCompany;
import com.eventticketing.core.venue.VenueSeatType;
import com.eventticketing.user.dto.reservation.ReservationDisplay;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 내 결제 목록 화면용 응답. 결제 정보에 더해 어떤 공연·좌석 결제인지 표시 정보를 함께 담는다.
 * paymentKey 같은 내부 식별자는 목록에 노출하지 않고, 필요 시 결제 상세({@link PaymentResponse})에서 제공한다.
 */
public record PaymentSummaryResponse(
        Long paymentId,
        Long reservationId,
        String orderId,
        Long amount,
        PaymentStatus status,
        PaymentProvider provider,
        LocalDateTime scheduleStartsAt,
        String eventTitle,
        String section,
        String rowName,
        String seatNumber,
        VenueSeatType seatType,
        String method,
        String cardIssuerCode,
        String cardIssuerName,
        String cardType,
        String easyPayProvider,
        List<String> seatLabels
) {
    // 다중 좌석 도입 이전 호출자 호환용. seatLabels는 빈 목록으로 채운다.
    public PaymentSummaryResponse(
            Long paymentId,
            Long reservationId,
            String orderId,
            Long amount,
            PaymentStatus status,
            PaymentProvider provider,
            LocalDateTime scheduleStartsAt,
            String eventTitle,
            String section,
            String rowName,
            String seatNumber,
            VenueSeatType seatType,
            String method,
            String cardIssuerCode,
            String cardIssuerName,
            String cardType,
            String easyPayProvider
    ) {
        this(paymentId, reservationId, orderId, amount, status, provider, scheduleStartsAt, eventTitle,
                section, rowName, seatNumber, seatType, method, cardIssuerCode, cardIssuerName, cardType,
                easyPayProvider, List.of());
    }

    public PaymentSummaryResponse(
            Long paymentId,
            Long reservationId,
            String orderId,
            Long amount,
            PaymentStatus status,
            PaymentProvider provider,
            LocalDateTime scheduleStartsAt,
            String eventTitle,
            String section,
            String rowName,
            String seatNumber,
            VenueSeatType seatType
    ) {
        this(
                paymentId,
                reservationId,
                orderId,
                amount,
                status,
                provider,
                scheduleStartsAt,
                eventTitle,
                section,
                rowName,
                seatNumber,
                seatType,
                null,
                null,
                null,
                null,
                null
        );
    }

    public static PaymentSummaryResponse of(Payment payment, ReservationDisplay display) {
        return new PaymentSummaryResponse(
                payment.getId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getProvider(),
                display == null ? null : display.scheduleStartsAt(),
                display == null ? null : display.eventTitle(),
                display == null ? null : display.section(),
                display == null ? null : display.rowName(),
                display == null ? null : display.seatNumber(),
                display == null ? null : display.seatType(),
                payment.getMethod(),
                payment.getCardIssuerCode(),
                TossCardCompany.displayNameOf(payment.getCardIssuerCode()),
                payment.getCardType(),
                payment.getEasyPayProvider(),
                display == null ? List.of() : display.seatLabels()
        );
    }
}
