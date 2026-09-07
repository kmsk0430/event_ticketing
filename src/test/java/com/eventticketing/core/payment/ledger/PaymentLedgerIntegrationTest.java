package com.eventticketing.core.payment.ledger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.eventticketing.core.payment.PaymentTransactionService;
import com.eventticketing.core.payment.PaymentStatus;
import com.eventticketing.core.payment.Payment;
import com.eventticketing.core.payment.PaymentProvider;
import com.eventticketing.core.payment.PaymentRepository;

@ActiveProfiles("test")
@SpringBootTest
class PaymentLedgerIntegrationTest {

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentLedgerEntryRepository ledgerRepository;

    @Autowired
    private PaymentTransactionService paymentTransactionService;

    @AfterEach
    void tearDown() {
        ledgerRepository.deleteAll();
        paymentRepository.deleteAll();
    }

    @DisplayName("승인 상태와 승인 원장을 같은 트랜잭션으로 기록한다")
    @Test
    void markApproved_recordsApprovalLedger() {
        Payment payment = confirmingPayment();

        paymentTransactionService.markApproved(payment.getId(), "payment-key", null);

        PaymentLedgerEntry entry = ledgerRepository
                .findByPaymentIdAndEntryType(payment.getId(), PaymentLedgerEntryType.APPROVAL)
                .orElseThrow();
        assertThat(paymentRepository.findOneById(payment.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.APPROVED);
        assertThat(entry.getAmount()).isEqualTo(10000L);
        assertThat(entry.getOperationKey()).isEqualTo("payment:%d:approval".formatted(payment.getId()));
    }

    @DisplayName("승인 확정을 다시 실행해도 승인 원장은 한 건만 남는다")
    @Test
    void markApproved_reentry_doesNotDuplicateLedger() {
        Payment payment = confirmingPayment();

        paymentTransactionService.markApproved(payment.getId(), "payment-key", null);
        paymentTransactionService.markApproved(payment.getId(), "payment-key", null);

        assertThat(ledgerRepository.findAll()).hasSize(1);
    }

    @DisplayName("동시에 승인 확정을 재시도해도 승인 원장은 한 건만 남는다")
    @Test
    void markApproved_concurrentReentry_doesNotDuplicateLedger() throws Exception {
        Payment payment = confirmingPayment();
        CountDownLatch start = new CountDownLatch(1);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> approveAfter(start, payment.getId()));
            var second = executor.submit(() -> approveAfter(start, payment.getId()));
            start.countDown();

            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(ledgerRepository.findAll()).hasSize(1);
    }

    private void approveAfter(CountDownLatch start, Long paymentId) {
        try {
            start.await();
            paymentTransactionService.markApproved(paymentId, "payment-key", null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private Payment confirmingPayment() {
        Payment payment = Payment.ready(1L, 2L, "ledger-order", 10000L, PaymentProvider.TOSS);
        payment.confirming("payment-key");
        return paymentRepository.saveAndFlush(payment);
    }
}
