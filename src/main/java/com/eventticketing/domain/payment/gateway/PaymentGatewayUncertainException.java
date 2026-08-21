package com.eventticketing.domain.payment.gateway;

/**
 * PG 호출의 응답을 받지 못해 성공과 실패를 확정할 수 없는 경우다.
 * 이 예외를 일반 실패로 처리하면 PG에서는 성공했는데 로컬 상태만 실패로 종결될 수 있다.
 */
public class PaymentGatewayUncertainException extends RuntimeException {

    public PaymentGatewayUncertainException(String message, Throwable cause) {
        super(message, cause);
    }
}
