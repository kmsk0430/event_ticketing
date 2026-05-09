package com.seatflow.seatflow.global.response;

import org.springframework.http.HttpStatus;

public record ApiResponse<T>(String code, HttpStatus status, String message, T data) {

    public ApiResponse(ErrorCode code, HttpStatus status, String message) {
        this(code.name(), status, message, null);
    }

    public ApiResponse(HttpStatus status, String message, T data) {
        this(String.valueOf(status.value()), status, message, data);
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
