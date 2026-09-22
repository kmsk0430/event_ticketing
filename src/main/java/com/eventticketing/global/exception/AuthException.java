package com.eventticketing.global.exception;

import com.eventticketing.global.response.ErrorCode;

/**
 * 인증 실패. 응답 message는 코드의 한글 문구, 예외 message(영어 진단)는 detail로 나간다.
 * 코드 없이 만든 예외는 UNAUTHORIZED로 떨어진다.
 */
public class AuthException extends RuntimeException {

    private final ErrorCode errorCode;

    public AuthException(String message) {
        this(ErrorCode.UNAUTHORIZED, message);
    }

    public AuthException(ErrorCode errorCode) {
        this(errorCode, errorCode.message());
    }

    public AuthException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
