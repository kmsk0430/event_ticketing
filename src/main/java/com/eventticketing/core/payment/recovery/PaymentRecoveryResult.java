package com.eventticketing.core.payment.recovery;

public record PaymentRecoveryResult(int scanned, int recovered, int failed) {
}
