package com.eventticketing.core.payment;

public interface PaymentMethodSalesProjection extends SalesTotalProjection {
    PaymentProvider getProvider();
    String getPaymentMethod();
}
