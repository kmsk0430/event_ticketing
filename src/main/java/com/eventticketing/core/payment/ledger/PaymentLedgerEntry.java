package com.eventticketing.core.payment.ledger;

import com.eventticketing.global.config.jpa.BaseEntity;
import com.eventticketing.global.config.jpa.EnumConverters;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;

@Entity
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_payment_ledger_operation", columnNames = "operation_key"),
                @UniqueConstraint(name = "uk_payment_ledger_payment_type", columnNames = {"payment_id", "entry_type"})
        },
        indexes = {
                @Index(name = "idx_payment_ledger_created_at", columnList = "created_at"),
                @Index(name = "idx_payment_ledger_reservation", columnList = "reservation_id")
        }
)
public class PaymentLedgerEntry extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long paymentId;

    @Column(nullable = false)
    private Long reservationId;

    @Column(nullable = false)
    private Long memberId;

    @Convert(converter = EnumConverters.PaymentLedgerEntryTypeConverter.class)
    @Column(nullable = false, length = 20)
    private PaymentLedgerEntryType entryType;

    @Column(nullable = false)
    private Long amount;

    @Convert(converter = EnumConverters.PaymentProviderConverter.class)
    @Column(nullable = false, length = 20)
    private PaymentProvider provider;

    @Column(nullable = false)
    private String orderId;

    private String paymentKey;

    private String method;

    @Convert(converter = EnumConverters.PaymentCancellationTypeConverter.class)
    @Column(length = 30)
    private PaymentCancellationType cancellationType;

    @Column(nullable = false, unique = true, length = 100)
    private String operationKey;

    private PaymentLedgerEntry(
            Payment payment,
            PaymentLedgerEntryType entryType,
            PaymentCancellationType cancellationType,
            String operationKey
    ) {
        this.paymentId = payment.getId();
        this.reservationId = payment.getReservationId();
        this.memberId = payment.getMemberId();
        this.entryType = entryType;
        this.amount = payment.getAmount();
        this.provider = payment.getProvider();
        this.orderId = payment.getOrderId();
        this.paymentKey = payment.getPaymentKey();
        this.method = payment.getMethod();
        this.cancellationType = cancellationType;
        this.operationKey = operationKey;
    }

    public static PaymentLedgerEntry approval(Payment payment) {
        return new PaymentLedgerEntry(
                payment,
                PaymentLedgerEntryType.APPROVAL,
                null,
                "payment:%d:approval".formatted(payment.getId())
        );
    }

    public static PaymentLedgerEntry refund(Payment payment) {
        if (payment.getCancellationType() == null
                || payment.getCancellationIdempotencyKey() == null
                || payment.getCancellationIdempotencyKey().isBlank()) {
            throw new IllegalStateException("Cancellation operation identity is required for refund ledger.");
        }
        return new PaymentLedgerEntry(
                payment,
                PaymentLedgerEntryType.REFUND,
                payment.getCancellationType(),
                "payment:%d:refund:%s".formatted(payment.getId(), payment.getCancellationIdempotencyKey())
        );
    }
}
