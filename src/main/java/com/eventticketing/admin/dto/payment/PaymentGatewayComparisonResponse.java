package com.eventticketing.admin.dto.payment;

import com.eventticketing.core.payment.gateway.PaymentGatewayStatus;
import com.eventticketing.core.payment.gateway.PaymentLookupResult;
import com.eventticketing.core.reservation.ReservationStatus;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 운영자가 수동 검토 결제의 로컬 상태와 PG 조회 결과를 대조하는 응답.
 * 사실(양쪽 스냅샷과 일치 여부)만 담고 처리 방향 판단은 운영자에게 남긴다.
 */
public record PaymentGatewayComparisonResponse(
        PaymentRecoveryTargetResponse payment,
        ReservationStatus reservationStatus,
        List<PaymentFailureResponse> unresolvedFailures,
        GatewayLookupOutcome lookupOutcome,
        GatewaySnapshot gateway,
        GatewayComparison comparison
) {

    public enum GatewayLookupOutcome {
        // PG 조회에 성공해 gateway·comparison이 채워진 상태.
        FOUND,
        // PG에 해당 결제가 없다. 승인 자체가 성립하지 않았을 가능성이 크다.
        NOT_FOUND,
        // timeout 등으로 PG 상태를 확인하지 못했다. 로컬 상태만 신뢰할 수 있다.
        LOOKUP_UNCERTAIN,
        // paymentKey가 없어 PG 조회 자체가 불가능하다.
        PAYMENT_KEY_MISSING
    }

    public record GatewaySnapshot(
            PaymentGatewayStatus status,
            String paymentKey,
            String orderId,
            Long amount,
            String method,
            OffsetDateTime approvedAt
    ) {

        public static GatewaySnapshot from(PaymentLookupResult result) {
            return new GatewaySnapshot(
                    result.status(),
                    result.paymentKey(),
                    result.orderId(),
                    result.amount(),
                    result.methodDetails() == null ? null : result.methodDetails().method(),
                    result.methodDetails() == null ? null : result.methodDetails().approvedAt()
            );
        }
    }

    public record GatewayComparison(
            boolean paymentKeyMatches,
            boolean orderIdMatches,
            boolean amountMatches,
            boolean methodMatches,
            boolean statusMatches,
            boolean matched
    ) {
    }
}
