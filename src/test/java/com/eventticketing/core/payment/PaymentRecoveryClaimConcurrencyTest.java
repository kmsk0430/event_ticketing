package com.eventticketing.core.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.core.env.Environment;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import com.eventticketing.core.payment.recovery.PaymentRecoveryClaimLostException;

@ActiveProfiles("test")
// 별도 스레드에서 커밋한 데이터도 컨텍스트 종료 시 create-drop으로 정리한다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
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

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Environment environment;

    @DisplayName("두 복구 작업자가 같은 결제를 claim하면 한 작업자만 선점한다")
    @Test
    void concurrentClaim_onlyOneWorkerOwnsPayment() throws InterruptedException {
        assertMariaDbLockTimeoutWhenApplicable();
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

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @DisplayName("후보를 미리 읽은 요청도 다른 작업자의 claim과 백오프를 최신 DB로 확인한다")
    @Test
    void staleRequestCannotOverwriteClaimOrBackoff() throws Exception {
        Payment payment = Payment.ready(1L, 1L, "stale-claim-order", 10000L, PaymentProvider.TOSS);
        payment.confirming("stale-key");
        Long id = paymentRepository.saveAndFlush(payment).getId();
        var em = entityManagerFactory.createEntityManager();
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                entityManagerFactory, new org.springframework.orm.jpa.EntityManagerHolder(em));
        ExecutorService otherWorker = Executors.newSingleThreadExecutor();
        try {
            em.find(Payment.class, id); // HTTP OSIV: 후보 조회가 먼저 엔티티를 캐시한다.
            assertThat(otherWorker.submit(() -> paymentTransactionService.claimRecovery(
                    id, PaymentStatus.CONFIRMING, "owner", Duration.ofSeconds(30))).get()).isTrue();
            assertThat(paymentTransactionService.claimRecovery(
                    id, PaymentStatus.CONFIRMING, "stale", Duration.ofSeconds(30))).isFalse();
            otherWorker.submit(() -> paymentTransactionService.scheduleRecoveryBackoff(
                    id, "owner", 5, Duration.ofMinutes(1), Duration.ofMinutes(15))).get();
            assertThat(paymentTransactionService.claimRecovery(
                    id, PaymentStatus.CONFIRMING, "too-early", Duration.ofSeconds(30))).isFalse();
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            em.close();
            otherWorker.shutdownNow();
        }
        Payment stored = paymentRepository.findById(id).orElseThrow();
        assertThat(stored.getRecoveryRetryCount()).isEqualTo(1);
        assertThat(stored.getRecoveryToken()).isNull();
        assertThat(stored.getNextRecoveryAt()).isAfter(java.time.LocalDateTime.now());
    }

    @DisplayName("만료된 이전 작업자는 새 소유자의 token과 재시도 횟수를 덮어쓰지 못한다")
    @Test
    void staleOwnerCannotWriteBackoff() throws Exception {
        Payment payment = Payment.ready(1L, 1L, "stale-owner-order", 10000L, PaymentProvider.TOSS);
        payment.confirming("stale-owner-key");
        Long id = paymentRepository.saveAndFlush(payment).getId();
        assertThat(paymentTransactionService.claimRecovery(id, PaymentStatus.CONFIRMING,
                "too-young", Duration.ofSeconds(30), Duration.ofMinutes(10))).isFalse();
        assertThat(paymentTransactionService.claimRecovery(id, PaymentStatus.CONFIRMING,
                "old-owner", Duration.ofSeconds(30))).isTrue();
        var em = entityManagerFactory.createEntityManager();
        org.springframework.transaction.support.TransactionSynchronizationManager.bindResource(
                entityManagerFactory, new org.springframework.orm.jpa.EntityManagerHolder(em));
        ExecutorService otherWorker = Executors.newSingleThreadExecutor();
        try {
            em.find(Payment.class, id);
            otherWorker.submit(() -> {
                jdbcTemplate.update("update payment set recovery_lease_until = ? where id = ?",
                        java.time.LocalDateTime.now().minusSeconds(1), id);
                return paymentTransactionService.claimRecovery(id, PaymentStatus.CONFIRMING,
                        "new-owner", Duration.ofSeconds(30));
            }).get();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> paymentTransactionService.scheduleRecoveryBackoff(
                    id, "old-owner", 5, Duration.ofMinutes(1), Duration.ofMinutes(15)))
                    .isInstanceOf(PaymentRecoveryClaimLostException.class);
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.unbindResource(entityManagerFactory);
            em.close();
            otherWorker.shutdownNow();
        }
        Payment stored = paymentRepository.findById(id).orElseThrow();
        assertThat(stored.getRecoveryToken()).isEqualTo("new-owner");
        assertThat(stored.getRecoveryRetryCount()).isZero();
    }

    private void assertMariaDbLockTimeoutWhenApplicable() {
        String databaseProduct = jdbcTemplate.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName());
        if (databaseProduct != null && databaseProduct.contains("MariaDB")) {
            Integer lockTimeout = jdbcTemplate.queryForObject(
                    "select @@innodb_lock_wait_timeout", Integer.class);
            assertThat(lockTimeout).isEqualTo(3);
            assertThat(((HikariDataSource) dataSource).getConnectionTimeout()).isEqualTo(5000L);
            assertThat(environment.getProperty(
                    "spring.jpa.properties.jakarta.persistence.lock.timeout")).isEqualTo("3000");
            assertThat(environment.getProperty(
                    "spring.jpa.properties.jakarta.persistence.query.timeout")).isEqualTo("5000");
        }
    }
}
