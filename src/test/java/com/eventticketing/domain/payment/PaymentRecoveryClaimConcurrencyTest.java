package com.eventticketing.domain.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
@TestPropertySource(properties = {
        "spring.jpa.show-sql=false",
        "spring.jpa.properties.hibernate.format_sql=false",
        "spring.datasource.hikari.maximum-pool-size=10"
})
class PaymentRecoveryClaimConcurrencyTest {

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentTransactionService paymentTransactionService;

    @DisplayName("두 복구 작업자가 같은 결제를 claim하면 한 작업자만 선점한다")
    @Test
    void concurrentClaim_onlyOneWorkerOwnsPayment() throws InterruptedException {
        paymentRepository.deleteAllInBatch();
        Payment payment = Payment.ready(1L, 1L, "claim-order-1", 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key");
        payment.approve("payment-key");
        payment.canceling(PaymentCancellationType.USER_REFUND);
        Long paymentId = paymentRepository.saveAndFlush(payment).getId();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        AtomicInteger claimed = new AtomicInteger();

        for (int index = 0; index < 2; index++) {
            String token = "worker-" + index;
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    if (paymentTransactionService.claimRecovery(
                            paymentId, PaymentStatus.CANCELING, token, Duration.ofSeconds(30))) {
                        claimed.incrementAndGet();
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        assertThat(claimed.get()).isEqualTo(1);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getRecoveryToken()).isNotBlank();
    }
}
