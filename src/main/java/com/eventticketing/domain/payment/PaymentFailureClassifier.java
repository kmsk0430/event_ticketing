package com.eventticketing.domain.payment;

import org.springframework.dao.TransientDataAccessException;

/**
 * PG 승인 이후에 생긴 실패를 "다시 시도하면 해소될 수 있는가" 기준으로 나눈다.
 *
 * <p>이 판단이 즉시 confirm 경로와 복구 스케줄러 경로에 따로 흩어져 있었고, 그 결과 같은 예외를
 * 한쪽은 즉시 보상 취소로, 다른 쪽은 백오프 재시도로 처리했다. 이미 승인(과금)된 결제를 되돌리는
 * 판단이라 두 경로가 어긋나면 사용자 돈이 걸린다. 한 곳에서만 판단하도록 모아 둔다.
 *
 * <p>일시적 실패로 보는 것은 스프링이 {@link TransientDataAccessException}으로 변환하는 오류다.
 * 락 획득 실패, 데드락, 쿼리 타임아웃이 여기 들어간다. 나머지는 재시도해도 결과가 같다고 보고
 * 영구 실패로 다룬다.
 *
 * <p>분류를 넓히는 것은 동작 변경이므로 신중해야 한다. 영구로 잘못 분류하면 기다리면 확정됐을
 * 결제를 환불하고, 일시적으로 잘못 분류하면 끝내 실패할 결제를 계속 붙잡는다.
 */
public final class PaymentFailureClassifier {

    private PaymentFailureClassifier() {
    }

    /**
     * 다시 시도하면 해소될 수 있는 실패인지 판단한다.
     *
     * <p>true 면 결제를 {@code APPROVED}로 남겨 복구 스케줄러에 넘기고, false 면 보상 취소한다.
     */
    public static boolean isTransient(RuntimeException exception) {
        return exception instanceof TransientDataAccessException;
    }
}
