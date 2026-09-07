package com.eventticketing.core.payment.recovery;

/**
 * 복구 결과를 기록하려는 시점에 이 작업자의 claim이 더 이상 유효하지 않은 경우다.
 * lease가 만료된 뒤 다른 작업자가 같은 결제를 claim했을 때 발생한다.
 *
 * <p>일반 실패와 달리 이 작업자는 재시도 횟수나 성공 상태를 기록하면 안 된다.
 * 새 소유자가 자기 처리 결과를 기록하므로, 복구 루프는 이 건을 건너뛰고 나머지를 계속 처리한다.
 * {@link IllegalStateException}을 확장해 기존 예외 매핑(409)을 그대로 유지한다.
 */
public class PaymentRecoveryClaimLostException extends IllegalStateException {

    public PaymentRecoveryClaimLostException(String message) {
        super(message);
    }
}
