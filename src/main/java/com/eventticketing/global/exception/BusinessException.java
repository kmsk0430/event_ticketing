package com.eventticketing.global.exception;

import com.eventticketing.global.response.ErrorCode;

/**
 * 클라이언트가 코드로 분기해야 하는 도메인 오류. HTTP 상태는 {@link ErrorCode}가 결정한다.
 *
 * <p>예외 message는 로그용 진단 문장이다. 기본값은 코드의 사용자 문구이고, 같은 코드 안에서 세부 원인을 남기고 싶을 때
 * 영어 진단 문장을 덧붙인다. 응답 message는 항상 {@link ErrorCode#message()}(한글 사용자 문구)가 나간다.
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, errorCode.message());
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, Throwable cause) {
        super(errorCode.message(), cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
