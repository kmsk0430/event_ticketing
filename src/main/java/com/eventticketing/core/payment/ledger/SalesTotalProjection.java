package com.eventticketing.core.payment.ledger;

public interface SalesTotalProjection {
    Long getApprovalAmount();
    Long getRefundAmount();
    Long getApprovalCount();
    Long getRefundCount();
}
