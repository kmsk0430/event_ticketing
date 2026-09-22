package com.eventticketing.global.exception;

import com.eventticketing.global.response.ApiResponse;
import com.eventticketing.global.response.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @DisplayName("도메인 예외는 ErrorCode가 HTTP 상태와 응답 code를 결정한다")
    @Test
    void businessExceptionUsesErrorCode() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleBusinessException(new BusinessException(ErrorCode.PAYMENT_CONFIRM_MISMATCH));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo("PAYMENT_CONFIRM_MISMATCH");
        assertThat(response.getBody().message()).contains("결제사 승인 결과가 주문 정보와 다릅니다");
    }

    @DisplayName("세부 진단 메시지를 덧붙여도 응답에는 코드의 사용자 문구만 나간다")
    @Test
    void businessExceptionKeepsCodeWithCustomMessage() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleBusinessException(
                new BusinessException(ErrorCode.PAYMENT_AMOUNT_MISMATCH, "expected 10000 but was 9000"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo("PAYMENT_AMOUNT_MISMATCH");
        assertThat(response.getBody().message()).isEqualTo(ErrorCode.PAYMENT_AMOUNT_MISMATCH.message());
    }

    @DisplayName("코드로 옮기지 않은 상태 오류는 CONFLICT, 인자 오류는 INVALID_REQUEST 코드로 내려간다")
    @Test
    void legacyExceptionsFallBackToGenericCodes() {
        ResponseEntity<ApiResponse<Void>> conflict =
                handler.handleIllegalStateException(new IllegalStateException("legacy"));
        ResponseEntity<ApiResponse<Void>> invalid =
                handler.handleIllegalArgumentException(new IllegalArgumentException("legacy"));

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getBody().code()).isEqualTo("CONFLICT");
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalid.getBody().code()).isEqualTo("INVALID_REQUEST");
    }

    @DisplayName("지원하지 않는 HTTP 메서드는 500이 아니라 405 METHOD_NOT_ALLOWED로 응답한다")
    @Test
    void methodNotSupportedIs405() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMethodNotSupported(
                new org.springframework.web.HttpRequestMethodNotSupportedException("DELETE"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().code()).isEqualTo("METHOD_NOT_ALLOWED");
    }

    @DisplayName("모든 ErrorCode는 이름이 응답 code와 같고 상태와 메시지를 가진다")
    @Test
    void everyErrorCodeIsComplete() {
        for (ErrorCode code : ErrorCode.values()) {
            assertThat(code.status()).as(code.name()).isNotNull();
            assertThat(code.message()).as(code.name() + " 사용자용 한글 문구").isNotBlank().matches(".*[가-힣].*");
            assertThat(handler.handleBusinessException(new BusinessException(code)).getBody().code())
                    .isEqualTo(code.name());
        }
    }
}
