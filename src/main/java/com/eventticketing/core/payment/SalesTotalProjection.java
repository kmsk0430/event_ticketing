package com.eventticketing.core.payment;

public interface SalesTotalProjection {
    Long getApprovalAmount();
    Long getRefundAmount();
    Long getApprovalCount();
    Long getRefundCount();
}
