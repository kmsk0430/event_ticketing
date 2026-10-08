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

    @DisplayName("대상 없음은 404, 잘못된 좌석 회차는 400, 좌석 충돌은 409로 응답한다")
    @Test
    void missingTargetsAndInvalidSelectionsHaveDistinctStatuses() {
        for (ErrorCode code : new ErrorCode[]{ErrorCode.EVENT_NOT_FOUND, ErrorCode.EVENT_SCHEDULE_NOT_FOUND,
                ErrorCode.SCHEDULE_SEAT_NOT_FOUND, ErrorCode.RESERVATION_NOT_FOUND, ErrorCode.PAYMENT_NOT_FOUND,
                ErrorCode.MEMBER_NOT_FOUND, ErrorCode.VENUE_NOT_FOUND, ErrorCode.VENUE_SEAT_NOT_FOUND,
                ErrorCode.SCHEDULE_SEAT_SECTION_NOT_FOUND, ErrorCode.ADMIN_MEMBER_NOT_FOUND}) {
            ResponseEntity<ApiResponse<Void>> response = handler.handleBusinessException(new BusinessException(code));
            assertThat(response.getStatusCode()).as(code.name()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().status()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(response.getBody().code()).isEqualTo(code.name());
        }
        assertThat(handler.handleBusinessException(new BusinessException(ErrorCode.SCHEDULE_SEAT_MISMATCH))
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(handler.handleBusinessException(new BusinessException(ErrorCode.SCHEDULE_SEAT_NOT_AVAILABLE))
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(handler.handleBusinessException(new BusinessException(ErrorCode.REFUNDABLE_PAYMENT_NOT_FOUND))
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @DisplayName("예상 밖 오류는 내부 진단을 노출하지 않고 500으로 응답한다")
    @Test
    void unexpectedExceptionHidesInternalDetails() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleException(new RuntimeException("private database details"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().detail()).isNull();
        assertThat(response.getBody().message()).doesNotContain("private database details");
    }

    @DisplayName("필수 파라미터 누락·형식 오류는 400 INVALID_REQUEST로 응답한다")
    @Test
    void parameterProblemsAre400() {
        ResponseEntity<ApiResponse<Void>> missing = handler.handleMissingParameter(
                new org.springframework.web.bind.MissingServletRequestParameterException("scheduleId", "Long"));
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missing.getBody().code()).isEqualTo("INVALID_REQUEST");
        assertThat(missing.getBody().detail()).isEqualTo("scheduleId is required");
    }

    @DisplayName("행 락 대기 초과·교착은 409 CONCURRENT_UPDATE로 응답한다")
    @Test
    void lockFailuresAre409() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleLockFailure(
                new org.springframework.dao.CannotAcquireLockException("deadlock"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo("CONCURRENT_UPDATE");
        assertThat(response.getBody().detail()).isEqualTo("CannotAcquireLockException");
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
