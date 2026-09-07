package com.eventticketing.core.payment.recovery;

/**
 * @param scanned   이 실행이 claim에 성공해 처리를 시작한 건수
 * @param recovered 성공 종결한 건수
 * @param failed    실패해 백오프를 예약한 건수
 * @param claimLost 처리 중 lease가 만료되어 다른 작업자에게 넘어가 결과를 기록하지 않은 건수
 */
public record PaymentRecoveryResult(int scanned, int recovered, int failed, int claimLost) {

    public PaymentRecoveryResult(int scanned, int recovered, int failed) {
        this(scanned, recovered, failed, 0);
    }
}
