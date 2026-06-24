package com.eventticketing.domain.payment.recovery;

public record PaymentRecoveryResult(int scanned, int recovered, int failed) {
}
