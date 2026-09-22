package com.eventticketing.global.response;

import org.springframework.http.HttpStatus;

/**
 * 공통 응답 봉투. 오류일 때 message는 사용자에게 그대로 보여 줄 한글 문구, detail은 영어 진단 문장이다.
 * 사용자 화면은 message만 쓰고 관리자 화면은 message와 detail을 함께 보여 준다. 성공 응답의 detail은 null이다.
 */
public record ApiResponse<T>(String code, HttpStatus status, String message, String detail, T data) {

    public ApiResponse(ErrorCode code, HttpStatus status, String message) {
        this(code.name(), status, message, null, null);
    }

    public ApiResponse(HttpStatus status, String message, T data) {
        this(String.valueOf(status.value()), status, message, null, data);
    }

    /** 오류 응답. detail이 코드의 사용자 문구와 같으면 중복이므로 비운다. */
    public static <T> ApiResponse<T> error(ErrorCode code, String detail) {
        boolean redundant = detail == null || detail.isBlank() || detail.equals(code.message());
        return new ApiResponse<>(code.name(), code.status(), code.message(), redundant ? null : detail, null);
    }

    public static <T> ApiResponse<T> of(ErrorCode code, HttpStatus status, String message) {
        return new ApiResponse<>(code, status, message);
    }

    public static <T> ApiResponse<T> of(HttpStatus status, String message, T data) {
        return new ApiResponse<>(status, message, data);
    }

    public static <T> ApiResponse<T> of(HttpStatus status, T data) {
        return of(status, status.name(), data);
    }

    public static <T> ApiResponse<T> of(HttpStatus status, String message) {
        return of(status, message, null);
    }

    public static <T> ApiResponse<T> of(ErrorCode code, HttpStatus status) {
        return of(code, status, status.name());
    }

    public static <T> ApiResponse<T> of(HttpStatus status) {
        return of(status, status.name());
    }

    public static <T> ApiResponse<T> ok(T data) {
        return of(HttpStatus.OK, data);
    }

    public static <T> ApiResponse<T> ok() {
        return of(HttpStatus.OK);
    }

}
