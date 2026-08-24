package com.eventticketing.core.payment.failure;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "payment_failure")
public class PaymentFailure extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long paymentId;

    @Convert(converter = EnumConverters.PaymentFailureTypeConverter.class)
    @Column(nullable = false, length = 50)
    private PaymentFailureType type;

    @Column(nullable = false, length = 1000)
    private String message;

    @Column(nullable = false)
    private int retryCount;

    @Column(nullable = false)
    private boolean resolved;

    @Builder
    private PaymentFailure(
            Long paymentId,
            PaymentFailureType type,
            String message,
            int retryCount,
            boolean resolved
    ) {
        this.paymentId = paymentId;
        this.type = type;
        this.message = message;
        this.retryCount = retryCount;
        this.resolved = resolved;
    }

    public static PaymentFailure unresolved(Long paymentId, PaymentFailureType type, Throwable exception) {
        return PaymentFailure.builder()
                .paymentId(paymentId)
                .type(type)
                .message(messageOf(exception))
                .retryCount(0)
                .resolved(false)
                .build();
    }

    private static String messageOf(Throwable exception) {
        if (exception == null) {
            return "Unknown payment failure.";
        }
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        return message.length() > 1000 ? message.substring(0, 1000) : message;
    }
}
