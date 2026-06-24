package com.eventticketing.domain.payment.failure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentFailureRepository extends JpaRepository<PaymentFailure, Long> {
}
