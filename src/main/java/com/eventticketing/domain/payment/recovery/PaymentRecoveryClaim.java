package com.eventticketing.domain.payment.recovery;

import com.eventticketing.domain.payment.Payment;

record PaymentRecoveryClaim(Payment payment, String token) {
}
