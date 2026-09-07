package com.eventticketing.core.payment.recovery;

import com.eventticketing.core.payment.gateway.PaymentGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentCancellationType;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;

/**
 * 처리 중 lease가 만료되어 다른 작업자가 claim을 가져간 건이 복구 배치를 중단시키지 않는지
 * 실제 트랜잭션·DB 경로로 확인한다. PG 호출만 대역이다.
 */
@ActiveProfiles("test")
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.format_sql=false"
})
class PaymentRecoveryClaimLossIntegrationTest {

    private static final String OTHER_WORKER = "other-worker";

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentTransactionService paymentTransactionService;

    @Autowired
    private PaymentRecoveryService paymentRecoveryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private PaymentGateway paymentGateway;

    @DisplayName("처리 중 claim을 잃은 건은 결과를 기록하지 않고 건너뛰며 나머지 배치는 계속 처리한다")
    @Test
    void claimLostDuringProcessing_skipsWithoutAbortingBatch() {
        Long firstId = saveStuckCanceling("claim-loss-order-1", "claim-loss-key-1");
        Long secondId = saveStuckCanceling("claim-loss-order-2", "claim-loss-key-2");

        // 첫 번째로 PG 취소가 호출되는 건에서 lease를 만료시키고 다른 작업자가 claim을 가져간다.
        // 이후 PG 취소는 두 건 모두 실패시켜 두 건이 같은 실패 경로를 타게 한다.
        AtomicBoolean takenOver = new AtomicBoolean(false);
        when(paymentGateway.cancel(anyString(), anyString(), any())).thenAnswer(invocation -> {
            String paymentKey = invocation.getArgument(0);
            if (takenOver.compareAndSet(false, true)) {
                Long paymentId = jdbcTemplate.queryForObject(
                        "select id from payment where payment_key = ?", Long.class, paymentKey);
                jdbcTemplate.update("update payment set recovery_lease_until = ? where id = ?",
                        LocalDateTime.now().minusSeconds(1), paymentId);
                assertThat(paymentTransactionService.claimRecovery(
                        paymentId, PaymentStatus.CANCELING, OTHER_WORKER, Duration.ofMinutes(5))).isTrue();
            }
            throw new IllegalStateException("PG unavailable.");
        });

        PaymentRecoveryResult result = paymentRecoveryService.recoverStuckCancelations(Duration.ZERO);

        assertThat(result.scanned()).isEqualTo(2);
        assertThat(result.recovered()).isZero();
        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.claimLost()).isEqualTo(1);

        Map<String, Object> first = readRecoveryColumns(firstId);
        Map<String, Object> second = readRecoveryColumns(secondId);
        Map<String, Object> lost = OTHER_WORKER.equals(first.get("recovery_token")) ? first : second;
        Map<String, Object> failed = lost == first ? second : first;

        // 잃은 건: 새 소유자의 token이 남고 이 작업자의 실패는 기록되지 않는다.
        assertThat(lost.get("recovery_token")).isEqualTo(OTHER_WORKER);
        assertThat(((Number) lost.get("recovery_retry_count")).intValue()).isZero();
        // 정상 실패 건: 재시도 1회 기록, 백오프 예약, token 해제.
        assertThat(failed.get("recovery_token")).isNull();
        assertThat(((Number) failed.get("recovery_retry_count")).intValue()).isEqualTo(1);
        assertThat(failed.get("next_recovery_at")).isNotNull();
    }

    private Long saveStuckCanceling(String orderId, String paymentKey) {
        Payment payment = Payment.ready(1L, 1L, orderId, 10000L, PaymentProvider.TOSS);
        payment.confirming(paymentKey);
        payment.approve(paymentKey);
        payment.canceling(PaymentCancellationType.USER_REFUND);
        Long id = paymentRepository.saveAndFlush(payment).getId();
        // 컨텍스트마다 떠 있는 실제 스케줄러(minAge 1분)에는 잡히지 않고, 이 테스트의 minAge 0 호출에는
        // 잡히도록 나이를 10초로 둔다. 스케줄러가 먼저 처리하면 이 호출의 집계를 검증할 수 없다.
        jdbcTemplate.update("update payment set updated_at = ? where id = ?",
                LocalDateTime.now().minusSeconds(10), id);
        return id;
    }

    private Map<String, Object> readRecoveryColumns(Long id) {
        return jdbcTemplate.queryForMap(
                "select recovery_token, recovery_retry_count, next_recovery_at from payment where id = ?", id);
    }
}
