package com.eventticketing.user.dto.payment;

import java.time.LocalDateTime;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentStatus;

public record PaymentReadyResponse(
        Long paymentId,
        Long reservationId,
        String orderId,
        Long amount,
        PaymentStatus status,
        // 결제 준비로 다시 채워진 선점 만료 시각. 화면 타이머가 이 값으로 갱신된다.
        LocalDateTime holdExpiredAt,
        String clientKey,
        String orderName,
        String successUrl,
        String failUrl
) {

    public static PaymentReadyResponse from(
            Payment payment,
            LocalDateTime holdExpiredAt,
            String clientKey,
            String orderName,
            String successUrl,
            String failUrl
    ) {
        return new PaymentReadyResponse(
                payment.getId(),
                payment.getReservationId(),
                payment.getOrderId(),
                payment.getAmount(),
                payment.getStatus(),
                holdExpiredAt,
                clientKey,
                orderName,
                successUrl,
                failUrl
        );
    }
}
