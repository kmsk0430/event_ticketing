package com.eventticketing.core.payment.ledger;

import com.eventticketing.core.payment.PaymentProvider;

public interface PaymentMethodSalesProjection extends SalesTotalProjection {
    PaymentProvider getProvider();
    String getPaymentMethod();
}
