package com.eventticketing.core.payment.recovery;

import com.eventticketing.core.payment.Payment;

record PaymentRecoveryClaim(Payment payment, String token) {
}
