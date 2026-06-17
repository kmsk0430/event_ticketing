package com.eventticketing.domain.payment;

import com.eventticketing.global.config.jpa.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "payment")
public class Payment extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long reservationId;

    @Column(nullable = false, unique = true)
    private String orderId;

    private String paymentKey;

    @Column(nullable = false)
    private Long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentProvider provider;

    @Builder
    private Payment(
            Long memberId,
            Long reservationId,
            String orderId,
            String paymentKey,
            Long amount,
            PaymentStatus status,
            PaymentProvider provider
    ) {
        this.memberId = memberId;
        this.reservationId = reservationId;
        this.orderId = orderId;
        this.paymentKey = paymentKey;
        this.amount = amount;
        this.status = status;
        this.provider = provider;
    }

    public static Payment ready(Long memberId, Long reservationId, String orderId, Long amount, PaymentProvider provider) {
        return Payment.builder()
                .memberId(memberId)
                .reservationId(reservationId)
                .orderId(orderId)
                .amount(amount)
                .status(PaymentStatus.READY)
                .provider(provider)
                .build();
    }

    public void approve(String paymentKey) {
        validateConfirming();
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.APPROVED;
    }

    public void validateReady() {
        if (this.status != PaymentStatus.READY) {
            throw new IllegalStateException("Only ready payment can be approved.");
        }
    }

    public void confirming() {
        validateReady();
        this.status = PaymentStatus.CONFIRMING;
    }

    public void confirmFail(String paymentKey) {
        if (this.status != PaymentStatus.CONFIRMING) {
            throw new IllegalStateException("Only confirming payment can fail confirm.");
        }
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.CONFIRM_FAILED;
    }

    public void fulfillmentFail() {
        if (this.status != PaymentStatus.APPROVED) {
            throw new IllegalStateException("Only approved payment can fail fulfillment.");
        }
        this.status = PaymentStatus.FULFILLMENT_FAILED;
    }

    public void canceling() {
        if (this.status != PaymentStatus.APPROVED
                && this.status != PaymentStatus.FULFILLMENT_FAILED
                && this.status != PaymentStatus.CANCEL_FAILED) {
            throw new IllegalStateException("Only approved or failed fulfillment payment can be canceling.");
        }
        this.status = PaymentStatus.CANCELING;
    }

    public void cancel() {
        if (this.status != PaymentStatus.READY && this.status != PaymentStatus.CANCELING) {
            throw new IllegalStateException("Only ready or canceling payment can be canceled.");
        }
        this.status = PaymentStatus.CANCELED;
    }

    public void cancelFail() {
        if (this.status != PaymentStatus.CANCELING) {
            throw new IllegalStateException("Only canceling payment can fail cancel.");
        }
        this.status = PaymentStatus.CANCEL_FAILED;
    }

    private void validateConfirming() {
        if (this.status != PaymentStatus.CONFIRMING) {
            throw new IllegalStateException("Only confirming payment can be approved.");
        }
    }
}
