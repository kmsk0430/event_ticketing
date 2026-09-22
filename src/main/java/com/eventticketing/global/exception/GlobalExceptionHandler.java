package com.eventticketing.global.exception;

import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    /**
     * 도메인 오류. 코드가 HTTP 상태·응답 code·사용자용 한글 message를 정하고,
     * 예외 message(영어 진단)는 코드 문구와 다를 때만 detail로 나간다.
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException exception) {
        return error(exception.getErrorCode(), exception.getMessage());
    }

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthException(AuthException exception) {
        return error(exception.getErrorCode(), exception.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleAccessDeniedException(AccessDeniedException exception) {
        return error(ErrorCode.FORBIDDEN, "Forbidden.");
    }

    // 아직 도메인 코드로 옮기지 않은 상태 오류. 사용자 화면은 CONFLICT의 기본 문구를, 관리자 화면은 detail까지 본다.
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalStateException(IllegalStateException exception) {
        return error(ErrorCode.CONFLICT, exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgumentException(IllegalArgumentException exception) {
        return error(ErrorCode.INVALID_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValidException(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getDefaultMessage())
                .orElse("Invalid request.");
        return error(ErrorCode.INVALID_REQUEST, detail);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception
    ) {
        String detail = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream())
                .findFirst()
                .map(MessageSourceResolvable::getDefaultMessage)
                .orElse("Invalid request.");
        return error(ErrorCode.INVALID_REQUEST, detail);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingRequestHeaderException(MissingRequestHeaderException exception) {
        return error(ErrorCode.INVALID_ACCESS_TOKEN, "Invalid access token.");
    }

    /**
     * refresh token 쿠키가 없는 요청이다. 아직 로그인한 적 없는 브라우저가 토큰 재발급을 시도하면
     * 정상적으로 발생하므로, 서버 오류(500)가 아니라 인증 실패(401)로 다룬다.
     * 토큰이 있지만 유효하지 않은 경우({@link AuthException})와 같은 코드를 쓴다.
     */
    @ExceptionHandler(MissingRequestCookieException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingRequestCookieException(MissingRequestCookieException exception) {
        return error(ErrorCode.INVALID_REFRESH_TOKEN, "Invalid refresh token.");
    }

    // 잘못된 HTTP 메서드는 서버 오류가 아니다. 기존에는 Exception 폴백으로 500이 나갔다.
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        return error(ErrorCode.METHOD_NOT_ALLOWED, exception.getMessage());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResourceFoundException(NoResourceFoundException exception) {
        return error(ErrorCode.NOT_FOUND, "Resource not found.");
    }

    // 예상하지 못한 예외는 내부 정보를 응답에 싣지 않는다.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleException(Exception exception) {
        log.error("Unhandled exception", exception);
        return error(ErrorCode.INTERNAL_ERROR, null);
    }

    private static ResponseEntity<ApiResponse<Void>> error(ErrorCode code, String detail) {
        return ResponseEntity.status(code.status()).body(ApiResponse.error(code, detail));
    }
}
