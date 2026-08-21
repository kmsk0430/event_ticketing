package com.eventticketing.domain.payment.failure;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PaymentFailureRepository extends JpaRepository<PaymentFailure, Long> {

    Page<PaymentFailure> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<PaymentFailure> findAllByResolvedOrderByCreatedAtDesc(boolean resolved, Pageable pageable);

    // PG 대조 화면에 함께 보여줄 해당 결제의 미해결 실패 이력. 재시도 상한이 있어 최근 10건이면 충분하다.
    List<PaymentFailure> findTop10ByPaymentIdAndResolvedFalseOrderByCreatedAtDesc(Long paymentId);

    // 복구 성공 시 해당 결제의 미해결 실패 이력을 일괄 종결 처리한다(append-only 이력은 유지, resolved만 갱신).
    @Modifying
    @Query("update PaymentFailure f set f.resolved = true where f.paymentId = :paymentId and f.resolved = false")
    void markResolvedByPaymentId(@Param("paymentId") Long paymentId);
}
